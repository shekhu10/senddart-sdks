//! HTTP core: the [`SendDart`] client, request building, and API-error
//! mapping shared by every service.

use std::collections::HashMap;
use std::fmt;
use std::sync::{Arc, Mutex};
use std::time::Duration;
#[cfg(test)]
use std::time::SystemTime;

use reqwest::header::HeaderMap;
use reqwest::{Method, RequestBuilder};
use serde::de::DeserializeOwned;
use serde_json::{from_value, Value};

use crate::services::*;
use crate::types::{
    retry_after_wait, ApiError, Error, IdResponse, PaginationParams, ResponseMeta, Result,
};

/// The production SendDart API host.
pub const DEFAULT_BASE_URL: &str = "https://www.senddart.com/api";

/// Default per-request timeout, in seconds. Overridable via
/// [`SendDartBuilder::timeout`]; `0` / [`SendDartBuilder::no_timeout`]
/// disables it. The long-running routes are given more — see
/// [`SendDartBuilder::timeout`].
pub const DEFAULT_TIMEOUT_SECS: u64 = 30;

/// Default number of automatic retries (up to `1 + max_retries` total
/// attempts). Overridable via [`SendDartBuilder::max_retries`]; `0` disables
/// retrying.
pub const DEFAULT_MAX_RETRIES: u32 = 2;

/// Upper bound (seconds) on any single backoff wait. Exponential backoff is
/// clamped to it; a `Retry-After` longer than it is not waited out at all —
/// the error is returned instead (see [`Config::execute`]).
const MAX_BACKOFF_SECS: f64 = 30.0;

/// Stands in for an id that must never reach the URL path (see [`seg`]). No
/// real segment can contain it: [`seg`] percent-encodes `!`.
const INVALID_SEGMENT: &str = "!invalid-id!";

/// The least time a request to a long-running route is given, or `None` for
/// every other request. Only `POST`s have a floor. A request to one of these
/// routes uses `max(configured timeout, floor)`: giving up sooner would
/// abandon work the server is still doing, leaving the caller unable to tell
/// whether it took effect.
fn timeout_floor(method: &Method, path: &str) -> Option<Duration> {
    if method != Method::POST {
        return None;
    }
    let path = path.split('?').next().unwrap_or(path);
    let parts: Vec<&str> = path.trim_matches('/').split('/').collect();
    let secs = match parts.as_slice() {
        ["emails", "batch"] | ["contacts", "batch"] => 120,
        ["audiences", _, "contacts", "batch"] => 120,
        ["audiences", _, "contacts", "import-sheet"] => 120,
        ["audiences", _, "contacts", "import"] => 300,
        ["audiences", _, "contacts", "import", "preview"] => 300,
        ["automations", _, "ai"] => 120,
        ["segments", _, "move"] => 300,
        _ => return None,
    };
    Some(Duration::from_secs(secs))
}

/// This crate's version (kept in sync with `Cargo.toml`).
pub const VERSION: &str = env!("CARGO_PKG_VERSION");

/// `User-Agent` header sent with every request.
pub const USER_AGENT: &str = concat!("senddart-rust/", env!("CARGO_PKG_VERSION"));

/// Longest `Idempotency-Key` the API accepts. The accepted range is
/// **1–255** characters measured after the server trims the value (the
/// storage column is `VARCHAR(255)`) — not 256. Anything outside it is a
/// `400 invalid_idempotency_key`.
///
/// The header is honoured by the sends — `POST /emails`, `POST /emails/batch`,
/// received-email reply/forward, campaign test sends, inbox reply/forward and
/// inbox draft send — by campaign create, send, continue and follow-up
/// create, and by event send (`POST /events/send`). Those are the methods
/// named `..._with_idempotency_key`; with a key they are also retried after a
/// generic `503`. Every other endpoint ignores the header (`POST /events`
/// included), so a retry there creates a second resource.
///
/// This crate does not check the length itself — the server is the
/// authority. The constant is exported so the rule is discoverable.
pub const IDEMPOTENCY_KEY_MAX_LEN: usize = 255;

/// Shared request configuration handed to every service (cheap `Arc` clone).
pub(crate) struct Config {
    api_key: String,
    base_url: String,
    client: reqwest::Client,
    /// The timeout the SDK-built `client` carries, so a long-running route
    /// can be given its floor. `None` when there is no timeout, and for a
    /// caller-supplied client, whose timeout cannot be read.
    timeout: Option<Duration>,
    /// Max automatic retries on 429/503 (see [`Config::execute`]).
    max_retries: u32,
    /// Status + headers of the last final response (see
    /// [`SendDart::last_response`]). Shared by every clone of the client.
    pub(crate) last_response: Mutex<Option<ResponseMeta>>,
}

impl fmt::Debug for Config {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("Config")
            .field("api_key", &"mb_***redacted***")
            .field("base_url", &self.base_url)
            .finish()
    }
}

impl Config {
    /// Start a request against `path` (leading slash) with auth + UA set. A
    /// long-running route (see [`timeout_floor`]) is given its floor when the
    /// configured timeout is shorter.
    pub(crate) fn request(&self, method: Method, path: &str) -> RequestBuilder {
        let floor = timeout_floor(&method, path);
        let req = self
            .client
            .request(method, format!("{}{}", self.base_url, path))
            .bearer_auth(&self.api_key)
            .header(reqwest::header::USER_AGENT, USER_AGENT);
        match (self.timeout, floor) {
            (Some(configured), Some(floor)) if floor > configured => req.timeout(floor),
            _ => req,
        }
    }

    /// The single request chokepoint: send `req`, and on HTTP `429`/`503`
    /// retry up to `max_retries` times, honoring `Retry-After` (else
    /// exponential backoff). Both the JSON ([`Config::send`]) and raw
    /// ([`Config::send_raw`]) paths funnel through here, so both inherit the
    /// configured timeout (carried by the [`reqwest::Client`]) and retry
    /// policy. Returns the final response status and fully-read body.
    ///
    /// Only eligible `429` and `503` responses retry. Partial work stops retries;
    /// writes need a pre-processing rejection or a supported operation key.
    /// A `429` retries only for a throttle that waiting clears
    /// (`rate_limit_exceeded`, or `reputation_limit_exceeded` marked
    /// retryable) — never for a quota. A `Retry-After` longer than
    /// [`MAX_BACKOFF_SECS`] is neither slept through nor shortened: the
    /// response is returned as it is, so the error carries the real wait.
    /// Other `5xx`, network errors and timeouts are never retried.
    ///
    /// A path holding an empty id, `.` or `..` (see [`seg`]) fails here with a
    /// `validation_error` of status `0`, before anything is sent.
    ///
    /// The final response's status and headers are also recorded for
    /// [`SendDart::last_response`] (intermediate retried attempts are not).
    async fn execute(
        &self,
        req: RequestBuilder,
    ) -> Result<(reqwest::StatusCode, HashMap<String, String>, Vec<u8>)> {
        let descriptor = req.try_clone().and_then(|r| r.build().ok());
        if descriptor
            .as_ref()
            .is_some_and(|r| r.url().path().contains(INVALID_SEGMENT))
        {
            return Err(Error::Api(Box::new(ApiError {
                status_code: 0,
                name: "validation_error".to_owned(),
                message: "an id in the request path is empty, \".\" or \"..\" — nothing was sent"
                    .to_owned(),
                ..Default::default()
            })));
        }
        // Buffer the request so it can be rebuilt per attempt. `try_clone`
        // yields a fresh builder for the in-memory bodies this SDK sends
        // (`.json(..)`); a non-cloneable streaming body returns `None`, in
        // which case we make a single attempt and cannot retry.
        let mut next = Some(req);
        let mut attempt: u32 = 0;
        loop {
            let current = next
                .take()
                .expect("request builder is present at the start of each attempt");
            // Pre-clone for a possible retry before `send` consumes `current`.
            let spare = current.try_clone();

            let resp = current.send().await?;
            let status = resp.status();
            let code = status.as_u16();
            let retryable = code == 429 || code == 503;
            let retry_after = parse_retry_after(resp.headers());
            // Asked to wait longer than this client sits through: hand the
            // response back, `Retry-After` included, rather than retry early.
            let too_long =
                retry_after.is_some_and(|wait| wait > Duration::from_secs_f64(MAX_BACKOFF_SECS));
            let wait = retry_after.unwrap_or_else(|| backoff_delay(attempt));
            let headers = header_map(resp.headers());
            // Read/drop the response before retrying. Partial or reserved work
            // is a terminal result even when its HTTP status is normally retryable.
            let bytes = resp.bytes().await?.to_vec();
            if !retryable
                || attempt >= self.max_retries
                || spare.is_none()
                || too_long
                || !retry_allowed(code, &bytes, descriptor.as_ref())
            {
                self.record(code, &headers);
                return Ok((status, headers, bytes));
            }
            tokio::time::sleep(wait).await;
            next = spare; // guaranteed `Some` here (checked above)
            attempt += 1;
        }
    }

    /// Execute a request and decode the JSON response; non-2xx statuses are
    /// mapped to [`Error::Api`] parsed from the standard error body.
    pub(crate) async fn send<T: DeserializeOwned>(&self, req: RequestBuilder) -> Result<T> {
        let (status, headers, bytes) = self.execute(req).await?;
        if !status.is_success() {
            return Err(api_error_with_headers(status.as_u16(), &bytes, headers));
        }
        serde_json::from_slice(&bytes).map_err(Error::Json)
    }

    /// Execute a request whose success response streams raw bytes (received
    /// attachment / RFC822 downloads). Errors are still JSON and are mapped
    /// like [`Config::send`].
    pub(crate) async fn send_raw(&self, req: RequestBuilder) -> Result<Vec<u8>> {
        let (status, headers, bytes) = self.execute(req).await?;
        if !status.is_success() {
            return Err(api_error_with_headers(status.as_u16(), &bytes, headers));
        }
        Ok(bytes)
    }

    /// Remember the final response for [`SendDart::last_response`]. A
    /// poisoned lock (a panic elsewhere while holding it) is recovered: the
    /// slot only ever holds plain data.
    fn record(&self, status: u16, headers: &HashMap<String, String>) {
        let mut slot = self
            .last_response
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        *slot = Some(ResponseMeta {
            status,
            headers: headers.clone(),
        });
    }
}

/// Copy response headers into a map keyed by lower-cased name; repeated
/// headers are joined with `", "` and non-UTF-8 values are skipped.
fn header_map(headers: &HeaderMap) -> HashMap<String, String> {
    let mut out: HashMap<String, String> = HashMap::new();
    for (name, value) in headers {
        let Ok(value) = value.to_str() else { continue };
        out.entry(name.as_str().to_owned())
            .and_modify(|existing| {
                existing.push_str(", ");
                existing.push_str(value);
            })
            .or_insert_with(|| value.to_owned());
    }
    out
}

fn retry_allowed(status: u16, raw: &[u8], request: Option<&reqwest::Request>) -> bool {
    let body: Value = serde_json::from_slice(raw).unwrap_or(Value::Null);
    if body["id"].as_str().is_some_and(|id| !id.is_empty())
        || body["sent_count"].as_f64().is_some_and(|count| count > 0.0)
        || body["sent"]
            .as_array()
            .is_some_and(|items| !items.is_empty())
        || body["reserved"]
            .as_array()
            .is_some_and(|items| !items.is_empty())
        || body["name"] == "batch_incomplete"
    {
        return false;
    }
    let Some(req) = request else {
        return false;
    };
    if status == 429 {
        // Only a throttle that waiting clears. The quota 429s
        // (daily_quota_exceeded, monthly_quota_exceeded, contact_limit_reached,
        // automation_quota_exceeded, ai_credits_exceeded, max_active_keys) and
        // any 429 this version cannot name are returned at once.
        return match body["name"].as_str() {
            Some("rate_limit_exceeded") => true,
            Some("reputation_limit_exceeded") => body["reputation"]["retryable"] == true,
            _ => false,
        };
    }
    if req.method() == Method::GET || req.method() == Method::HEAD {
        return true;
    }
    if matches!(
        body["name"].as_str(),
        Some(
            "service_unavailable"
                | "sending_service_unavailable"
                | "sending_configuration_unavailable"
                | "contacts_busy"
                | "contacts_timeout"
        )
    ) {
        return true;
    }
    let path = req.url().path();
    let parts: Vec<_> = path.rsplit('/').collect();
    let send_path = path.ends_with("/emails")
        || path.ends_with("/emails/batch")
        || (parts.len() >= 4
            && matches!(parts[0], "reply" | "forward")
            && !parts[1].is_empty()
            && parts[2] == "receiving"
            && parts[3] == "emails")
        // Inbox answers and draft sends honour the key too:
        // /inboxes/:id/threads/:tid/emails/:eid/(reply|forward), /inboxes/:id/drafts/:did/send
        // Every id segment must be non-empty, as for received-email answers.
        || (parts.len() >= 7
            && matches!(parts[0], "reply" | "forward")
            && !parts[1].is_empty()
            && parts[2] == "emails"
            && !parts[3].is_empty()
            && parts[4] == "threads"
            && !parts[5].is_empty()
            && parts[6] == "inboxes")
        || (parts.len() >= 5
            && parts[0] == "send"
            && !parts[1].is_empty()
            && parts[2] == "drafts"
            && !parts[3].is_empty()
            && parts[4] == "inboxes")
        // Campaign create, and its test, follow-up create, send and continue:
        // /campaigns, /campaigns/:id/(test|followups|send|continue).
        || path.ends_with("/campaigns")
        || (parts.len() >= 3
            && matches!(parts[0], "test" | "followups" | "send" | "continue")
            && !parts[1].is_empty()
            && parts[2] == "campaigns")
        // Event send — not POST /events, which records a definition.
        || path.ends_with("/events/send");
    req.method() == Method::POST
        && send_path
        && req
            .headers()
            .get("Idempotency-Key")
            .and_then(|v| v.to_str().ok())
            .is_some_and(|key| !key.trim().is_empty())
}

/// Parse a `Retry-After` header into a wait duration, uncapped. Accepts an
/// integer/decimal number of seconds (negative treated as `0`) or an
/// HTTP-date; returns `None` when the header is absent or unparseable.
fn parse_retry_after(headers: &HeaderMap) -> Option<Duration> {
    let raw = headers.get(reqwest::header::RETRY_AFTER)?.to_str().ok()?;
    retry_after_wait(raw)
}

/// Exponential backoff for retry `attempt` (0-based): `min(30s, 0.5s * 2^attempt)`.
fn backoff_delay(attempt: u32) -> Duration {
    let secs = (0.5 * 2f64.powi(attempt as i32)).min(MAX_BACKOFF_SECS);
    Duration::from_secs_f64(secs)
}

/// Parse the standard `{ statusCode, name, message }` error body, falling
/// back to the HTTP status when the body is absent or malformed.
///
/// Some errors are a superset of the envelope; the additive `limit`,
/// `reputation` and `sent`/`sent_count` fields are parsed here too, and the
/// raw body is retained so extras this version does not model stay reachable.
fn api_error(status: u16, body: &[u8]) -> Error {
    let parsed: Option<Value> = serde_json::from_slice(body).ok();
    // Read field by field: an additive field in a shape this SDK version does
    // not expect must never cost the caller the envelope itself.
    let obj = parsed.as_ref().and_then(Value::as_object);
    let field = |key: &str| obj.and_then(|o| o.get(key));
    /// Decode one additive field, yielding `None` when it is absent or has a
    /// shape this version does not understand.
    fn detail<T: DeserializeOwned>(v: Option<&Value>) -> Option<T> {
        v.cloned().and_then(|v| from_value(v).ok())
    }

    let sent: Vec<IdResponse> = detail(field("sent")).unwrap_or_default();
    let sent_count = field("sent_count")
        .and_then(Value::as_u64)
        .map(|n| n as u32)
        .unwrap_or(sent.len() as u32);

    Error::Api(Box::new(ApiError {
        status_code: status,
        name: field("name")
            .and_then(Value::as_str)
            .unwrap_or("application_error")
            .to_owned(),
        message: field("message")
            .and_then(Value::as_str)
            .map(str::to_owned)
            .unwrap_or_else(|| format!("Request failed with status {status}")),
        limit: detail(field("limit")),
        reputation: detail(field("reputation")),
        sent,
        sent_count,
        body: parsed,
        headers: HashMap::new(),
    }))
}

/// [`api_error`] plus the response headers (rate-limit headers on a `429`).
fn api_error_with_headers(status: u16, body: &[u8], headers: HashMap<String, String>) -> Error {
    let mut err = api_error(status, body);
    if let Error::Api(api) = &mut err {
        api.headers = headers;
    }
    err
}

/// Percent-encode a single URL path segment (RFC 3986 unreserved characters
/// pass through) so an id like `user@example.com` — or a hostile one like
/// `../api-keys` — can never traverse the URL path and hit a different
/// endpoint.
///
/// An empty id, `.` and `..` are refused: dots are unreserved, so `..` would
/// address the parent resource and an empty id the collection. They come back
/// as [`INVALID_SEGMENT`], which [`Config::execute`] turns into an error
/// before any request is sent.
pub(crate) fn seg(s: &str) -> String {
    if s.is_empty() || s == "." || s == ".." {
        return INVALID_SEGMENT.to_owned();
    }
    let mut out = String::with_capacity(s.len());
    for b in s.bytes() {
        match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => {
                out.push(b as char);
            }
            _ => out.push_str(&format!("%{b:02X}")),
        }
    }
    out
}

/// Turn optional pagination params into query pairs (empty when `None`).
pub(crate) fn page_query(params: Option<&PaginationParams>) -> Vec<(&'static str, String)> {
    params.map(PaginationParams::to_query).unwrap_or_default()
}

/// The SendDart API client. One field per resource:
///
/// ```no_run
/// use senddart::SendDart;
///
/// let senddart = SendDart::new("mb_xxxxxxxxx");
/// // senddart.emails, senddart.domains, senddart.contacts, …
/// ```
#[derive(Clone, Debug)]
pub struct SendDart {
    pub emails: EmailsSvc,
    pub batch: BatchSvc,
    pub domains: DomainsSvc,
    pub audiences: AudiencesSvc,
    pub contacts: ContactsSvc,
    pub contact_properties: ContactPropertiesSvc,
    pub campaigns: CampaignsSvc,
    pub segments: SegmentsSvc,
    pub topics: TopicsSvc,
    pub templates: TemplatesSvc,
    pub automations: AutomationsSvc,
    pub webhooks: WebhooksSvc,
    pub logs: LogsSvc,
    pub events: EventsSvc,
    pub api_keys: ApiKeysSvc,
    pub polls: PollsSvc,
    /// The account the API key belongs to (`GET /user`).
    pub account: AccountSvc,
    /// Shared inboxes, with `labels`, `threads`, `drafts` and `agent`.
    pub inboxes: InboxesSvc,
    /// Addresses the account will not send to.
    pub suppressions: SuppressionsSvc,
    /// Usage meters and limits (`GET /usage`).
    pub usage: UsageSvc,
    /// Sending capacity of the account and each domain (`GET /reputation`).
    pub reputation: ReputationSvc,
    config: Arc<Config>,
}

impl SendDart {
    /// Status and headers of the most recent HTTP response this client
    /// received — success or API error, after any automatic retries — or
    /// `None` before the first one. Use it to read `RateLimit-*` headers
    /// after a successful call:
    ///
    /// ```no_run
    /// # async fn run(senddart: senddart::SendDart, email: senddart::SendEmailOptions) -> senddart::Result<()> {
    /// senddart.emails.send(email).await?;
    /// if let Some(meta) = senddart.last_response() {
    ///     println!("{:?} sends left this window", meta.rate_limit().remaining);
    /// }
    /// # Ok(()) }
    /// ```
    ///
    /// The slot is shared by every clone of this client, so under concurrent
    /// calls it holds whichever response finished last — read it right after
    /// your own `.await`, or use [`ApiError::headers`] on a failed call, which
    /// always belongs to that call. A transport failure (no response) leaves
    /// it unchanged.
    pub fn last_response(&self) -> Option<ResponseMeta> {
        self.config
            .last_response
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner())
            .clone()
    }
    /// Create a client against the production API (`https://www.senddart.com/api`)
    /// with the default 30s timeout and up to 2 retries.
    pub fn new(api_key: impl Into<String>) -> Self {
        Self::builder(api_key).build()
    }

    /// Point the client at a different host (a proxy, a staging environment,
    /// or a local test stub). A trailing `/` on `base_url` is trimmed. Keeps
    /// the default timeout and retry policy.
    pub fn with_base_url(api_key: impl Into<String>, base_url: impl Into<String>) -> Self {
        Self::builder(api_key).base_url(base_url).build()
    }

    /// Full control: bring your own [`reqwest::Client`] (timeouts, proxies,
    /// connection pools). The supplied client's own timeout applies; the
    /// builder's `timeout` is not imposed on a user-supplied client, and
    /// neither are the long-route floors — see [`SendDartBuilder::client`]
    /// for what that means. The default retry policy still applies — use
    /// [`SendDart::builder`] to change it.
    pub fn with_client(
        api_key: impl Into<String>,
        base_url: impl Into<String>,
        client: reqwest::Client,
    ) -> Self {
        Self::builder(api_key)
            .base_url(base_url)
            .client(client)
            .build()
    }

    /// Start a [`SendDartBuilder`] to configure the base URL, request
    /// timeout, retry count, or an entirely custom [`reqwest::Client`].
    pub fn builder(api_key: impl Into<String>) -> SendDartBuilder {
        SendDartBuilder::new(api_key)
    }
}

/// Builder for a [`SendDart`] client. Configures the base URL, the
/// per-request timeout (default 30s), the automatic-retry count (default 2),
/// and optionally a bring-your-own [`reqwest::Client`].
pub struct SendDartBuilder {
    api_key: String,
    base_url: String,
    timeout: Option<Duration>,
    max_retries: u32,
    client: Option<reqwest::Client>,
}

impl fmt::Debug for SendDartBuilder {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("SendDartBuilder")
            .field("api_key", &"mb_***redacted***")
            .field("base_url", &self.base_url)
            .field("timeout", &self.timeout)
            .field("max_retries", &self.max_retries)
            .field("client", &self.client.is_some())
            .finish()
    }
}

impl SendDartBuilder {
    fn new(api_key: impl Into<String>) -> Self {
        Self {
            api_key: api_key.into(),
            base_url: DEFAULT_BASE_URL.to_owned(),
            timeout: Some(Duration::from_secs(DEFAULT_TIMEOUT_SECS)),
            max_retries: DEFAULT_MAX_RETRIES,
            client: None,
        }
    }

    /// Override the API host. A trailing `/` is trimmed at build time.
    pub fn base_url(mut self, base_url: impl Into<String>) -> Self {
        self.base_url = base_url.into();
        self
    }

    /// Set the per-request timeout applied to every call (JSON and raw). A
    /// zero duration disables it (equivalent to [`Self::no_timeout`]). Ignored
    /// when a client is supplied via [`Self::client`].
    ///
    /// The routes that legitimately run longer use `max(timeout, floor)`, so
    /// a short timeout never abandons work the server is still doing:
    ///
    /// | Route | Floor |
    /// |---|---|
    /// | `POST /emails/batch` | 120 s |
    /// | `POST /contacts/batch`, `POST /audiences/:id/contacts/batch` | 120 s |
    /// | `POST /audiences/:id/contacts/import`, `.../import/preview` | 300 s |
    /// | `POST /audiences/:id/contacts/import-sheet` | 120 s |
    /// | `POST /automations/:id/ai` | 120 s |
    /// | `POST /segments/:id/move` | 300 s |
    ///
    /// With no timeout at all, those routes stay unbounded too.
    pub fn timeout(mut self, timeout: Duration) -> Self {
        self.timeout = if timeout.is_zero() {
            None
        } else {
            Some(timeout)
        };
        self
    }

    /// Disable the request timeout entirely.
    pub fn no_timeout(mut self) -> Self {
        self.timeout = None;
        self
    }

    /// Set the maximum number of automatic retries on HTTP `429`/`503`
    /// (`0` disables retrying; total attempts are `1 + max_retries`).
    pub fn max_retries(mut self, max_retries: u32) -> Self {
        self.max_retries = max_retries;
        self
    }

    /// Escape hatch: use a fully custom [`reqwest::Client`]. Its own timeout,
    /// proxy, and pool settings apply as-is; the builder's [`Self::timeout`]
    /// is not imposed on it.
    ///
    /// Two things the built-in client does are then yours to keep:
    ///
    /// * **Long-route floors.** The crate cannot read your client's timeout,
    ///   so it does not raise it on the long-running routes listed under
    ///   [`Self::timeout`]. Give your client no timeout, or one of at least
    ///   300 s, or a batch send or contact import can be cut off while the
    ///   server is still working on it.
    /// * **No redirects.** The built-in client refuses them; build yours
    ///   with `.redirect(reqwest::redirect::Policy::none())` to do the same.
    pub fn client(mut self, client: reqwest::Client) -> Self {
        self.client = Some(client);
        self
    }

    /// Build the [`SendDart`] client.
    pub fn build(self) -> SendDart {
        // A caller-supplied client keeps its own timeout, which the crate
        // cannot read — so there is none to raise to a long route's floor.
        let timeout = if self.client.is_some() {
            None
        } else {
            self.timeout
        };
        let client = self.client.unwrap_or_else(|| {
            let mut builder =
                reqwest::Client::builder().redirect(reqwest::redirect::Policy::none());
            if let Some(timeout) = self.timeout {
                builder = builder.timeout(timeout);
            }
            builder.build().expect("failed to build reqwest client")
        });

        let config = Arc::new(Config {
            api_key: self.api_key,
            base_url: self.base_url.trim_end_matches('/').to_owned(),
            client,
            timeout,
            max_retries: self.max_retries,
            last_response: Mutex::new(None),
        });
        SendDart {
            emails: EmailsSvc::new(Arc::clone(&config)),
            batch: BatchSvc::new(Arc::clone(&config)),
            domains: DomainsSvc::new(Arc::clone(&config)),
            audiences: AudiencesSvc::new(Arc::clone(&config)),
            contacts: ContactsSvc::new(Arc::clone(&config)),
            contact_properties: ContactPropertiesSvc::new(Arc::clone(&config)),
            campaigns: CampaignsSvc::new(Arc::clone(&config)),
            segments: SegmentsSvc::new(Arc::clone(&config)),
            topics: TopicsSvc::new(Arc::clone(&config)),
            templates: TemplatesSvc::new(Arc::clone(&config)),
            automations: AutomationsSvc::new(Arc::clone(&config)),
            webhooks: WebhooksSvc::new(Arc::clone(&config)),
            logs: LogsSvc::new(Arc::clone(&config)),
            events: EventsSvc::new(Arc::clone(&config)),
            api_keys: ApiKeysSvc::new(Arc::clone(&config)),
            polls: PollsSvc::new(Arc::clone(&config)),
            account: AccountSvc::new(Arc::clone(&config)),
            inboxes: InboxesSvc::new(Arc::clone(&config)),
            suppressions: SuppressionsSvc::new(Arc::clone(&config)),
            usage: UsageSvc::new(Arc::clone(&config)),
            reputation: ReputationSvc::new(Arc::clone(&config)),
            config,
        }
    }
}

#[cfg(test)]
#[path = "recovery_tests.rs"]
mod recovery_tests;

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn inbox_sends_retry_a_503_only_with_an_idempotency_key() {
        let client = reqwest::Client::new();
        let body = br#"{"statusCode":503,"name":"application_error","message":"busy"}"#;
        for path in [
            "/api/inboxes/inb_1/drafts/drf_1/send",
            "/api/inboxes/inb_1/threads/thr_1/emails/msg_1/reply",
            "/api/inboxes/inb_1/threads/thr_1/emails/msg_1/forward",
        ] {
            let url = format!("http://127.0.0.1{path}");
            let keyed = client
                .post(&url)
                .header("Idempotency-Key", "k1")
                .build()
                .unwrap();
            assert!(retry_allowed(503, body, Some(&keyed)), "{path}");
            let bare = client.post(&url).build().unwrap();
            assert!(!retry_allowed(503, body, Some(&bare)), "{path}");
        }
        let create = client
            .post("http://127.0.0.1/api/inboxes/inb_1/drafts")
            .header("Idempotency-Key", "k1")
            .build()
            .unwrap();
        assert!(!retry_allowed(503, body, Some(&create)));
    }

    /// Campaign create, test, follow-up create, send and continue, and event
    /// send, retry a generic 503 only with a key; POST /events (an event
    /// definition), an empty id, a trailing slash and a GET-shaped look-alike
    /// never do.
    #[test]
    fn campaign_and_event_sends_retry_a_503_only_with_an_idempotency_key() {
        let client = reqwest::Client::new();
        let body = br#"{"statusCode":503,"name":"application_error","message":"busy"}"#;
        let keyed = |path: &str| {
            client
                .post(format!("http://127.0.0.1{path}"))
                .header("Idempotency-Key", "k1")
                .build()
                .unwrap()
        };
        for path in [
            "/api/campaigns",
            "/api/campaigns/cmp_1/test",
            "/api/campaigns/cmp_1/followups",
            "/api/campaigns/cmp_1/send",
            "/api/campaigns/cmp_1/continue",
            "/api/events/send",
        ] {
            assert!(retry_allowed(503, body, Some(&keyed(path))), "{path}");
            let bare = client
                .post(format!("http://127.0.0.1{path}"))
                .build()
                .unwrap();
            assert!(!retry_allowed(503, body, Some(&bare)), "{path}");
            let blank = client
                .post(format!("http://127.0.0.1{path}"))
                .header("Idempotency-Key", "  ")
                .build()
                .unwrap();
            assert!(!retry_allowed(503, body, Some(&blank)), "{path}");
        }
        for path in [
            "/api/events",
            "/api/campaigns/",
            "/api/campaigns//send",
            "/api/campaigns/cmp_1/send/",
            "/api/campaigns/cmp_1/cancel",
            "/api/campaigns/cmp_1/duplicate",
            "/api/campaigns/cmp_1/followups/fu_1",
            "/api/events/send/",
        ] {
            assert!(!retry_allowed(503, body, Some(&keyed(path))), "{path}");
        }
        let read = client
            .patch("http://127.0.0.1/api/campaigns/cmp_1/send")
            .header("Idempotency-Key", "k1")
            .build()
            .unwrap();
        assert!(!retry_allowed(503, body, Some(&read)));
    }

    #[test]
    fn seg_passes_unreserved_and_encodes_the_rest() {
        assert_eq!(seg("em_abc123"), "em_abc123");
        assert_eq!(seg("user@example.com"), "user%40example.com");
        assert_eq!(seg("../api-keys"), "..%2Fapi-keys");
        assert_eq!(seg("a b"), "a%20b");
        // Dots inside a longer id are an ordinary id.
        assert_eq!(seg("..."), "...");
        assert_eq!(seg(".a"), ".a");
        assert_eq!(seg("a..b"), "a..b");
    }

    /// An empty id, `.` and `..` would address the collection or the parent
    /// resource, so they never become a path segment.
    #[test]
    fn seg_refuses_empty_and_dot_segments() {
        for id in ["", ".", ".."] {
            assert_eq!(seg(id), INVALID_SEGMENT, "{id:?}");
        }
        // The stand-in survives URL parsing as written and cannot be spelled
        // through `seg` itself, so a real id never trips the check.
        let url = reqwest::Url::parse(&format!("https://x.test/api/emails/{}", seg(".."))).unwrap();
        assert!(url.path().contains(INVALID_SEGMENT));
        assert_ne!(seg(INVALID_SEGMENT), INVALID_SEGMENT);
    }

    /// The long-running routes get a floor; everything else, and every
    /// non-POST, gets none.
    #[test]
    fn timeout_floor_covers_only_the_long_running_posts() {
        let floor = |method: Method, path: &str| timeout_floor(&method, path).map(|d| d.as_secs());
        for (path, secs) in [
            ("/emails/batch", 120),
            ("/contacts/batch", 120),
            ("/audiences/aud_1/contacts/batch", 120),
            ("/audiences/aud_1/contacts/import", 300),
            ("/audiences/aud_1/contacts/import/preview", 300),
            ("/audiences/aud_1/contacts/import-sheet", 120),
            ("/automations/aut_1/ai", 120),
            ("/segments/seg_1/move", 300),
            ("/contacts/batch?on_conflict=skip", 120),
        ] {
            assert_eq!(floor(Method::POST, path), Some(secs), "{path}");
        }
        for path in [
            "/emails",
            "/audiences/aud_1/contacts/import/upload",
            "/suppressions/batch/add",
            "/campaigns/cmp_1/send",
        ] {
            assert_eq!(floor(Method::POST, path), None, "{path}");
        }
        assert_eq!(floor(Method::GET, "/emails/batch"), None);
        assert_eq!(floor(Method::GET, "/segments/seg_1/move"), None);
    }

    /// A long route's request carries `max(configured, floor)`; an ordinary
    /// one, and any request with no configured timeout, carries no override.
    #[test]
    fn requests_to_long_routes_carry_the_floor() {
        let config = |timeout: Option<Duration>| Config {
            api_key: "mb_test".into(),
            base_url: "http://127.0.0.1".into(),
            client: reqwest::Client::new(),
            timeout,
            max_retries: 0,
            last_response: Default::default(),
        };
        let timeout_of = |c: &Config, method: Method, path: &str| {
            c.request(method, path).build().unwrap().timeout().copied()
        };
        let secs = Duration::from_secs;

        let short = config(Some(secs(5)));
        assert_eq!(
            timeout_of(&short, Method::POST, "/emails/batch"),
            Some(secs(120))
        );
        assert_eq!(
            timeout_of(&short, Method::POST, "/segments/seg_1/move"),
            Some(secs(300))
        );
        assert_eq!(timeout_of(&short, Method::POST, "/emails"), None);
        assert_eq!(timeout_of(&short, Method::GET, "/emails/batch"), None);

        // Above the floor, the configured timeout (carried by the client) stands.
        let long = config(Some(secs(600)));
        assert_eq!(timeout_of(&long, Method::POST, "/emails/batch"), None);

        // No timeout — or a caller's own client — is never given one.
        let none = config(None);
        assert_eq!(timeout_of(&none, Method::POST, "/emails/batch"), None);
    }

    /// The builder records the timeout only for the client it builds itself.
    #[test]
    fn builder_tracks_the_timeout_it_configured() {
        let secs = Duration::from_secs;
        assert_eq!(SendDart::new("mb_test").config.timeout, Some(secs(30)));
        let custom = SendDart::builder("mb_test").timeout(secs(5)).build();
        assert_eq!(custom.config.timeout, Some(secs(5)));
        assert_eq!(
            SendDart::builder("mb_test")
                .no_timeout()
                .build()
                .config
                .timeout,
            None
        );
        let own = SendDart::builder("mb_test")
            .timeout(secs(5))
            .client(reqwest::Client::new())
            .build();
        assert_eq!(
            own.config.timeout, None,
            "a supplied client's timeout is unknown"
        );
    }

    /// A 429 retries only for a throttle that waiting clears.
    #[test]
    fn a_429_retries_only_for_transient_throttles() {
        let post = reqwest::Client::new()
            .post("http://127.0.0.1/api/emails")
            .build()
            .unwrap();
        let get = reqwest::Client::new()
            .get("http://127.0.0.1/api/domains")
            .build()
            .unwrap();
        for (body, retry) in [
            (r#"{"name":"rate_limit_exceeded"}"#, true),
            (
                r#"{"name":"reputation_limit_exceeded","reputation":{"retryable":true,"scope":"domain"}}"#,
                true,
            ),
            (
                r#"{"name":"reputation_limit_exceeded","reputation":{"retryable":false,"scope":"tenant"}}"#,
                false,
            ),
            (r#"{"name":"reputation_limit_exceeded"}"#, false),
            (r#"{"name":"daily_quota_exceeded"}"#, false),
            (r#"{"name":"monthly_quota_exceeded"}"#, false),
            (r#"{"name":"contact_limit_reached"}"#, false),
            (r#"{"name":"automation_quota_exceeded"}"#, false),
            (r#"{"name":"ai_credits_exceeded"}"#, false),
            (r#"{"name":"max_active_keys"}"#, false),
            (r#"{}"#, false),
            ("too many requests", false),
        ] {
            assert_eq!(
                retry_allowed(429, body.as_bytes(), Some(&post)),
                retry,
                "POST {body}"
            );
            assert_eq!(
                retry_allowed(429, body.as_bytes(), Some(&get)),
                retry,
                "GET {body}"
            );
        }
    }

    /// Grab the `ApiError` out of an `Error`, failing the test otherwise.
    fn expect_api(e: Error) -> ApiError {
        match e {
            Error::Api(api) => *api,
            other => panic!("expected Api error, got {other:?}"),
        }
    }

    #[test]
    fn api_error_parses_standard_body_and_falls_back() {
        let api = expect_api(api_error(
            422,
            br#"{"statusCode":422,"name":"validation_error","message":"domain is required"}"#,
        ));
        assert_eq!(api.status_code, 422);
        assert_eq!(api.name, "validation_error");
        assert_eq!(api.message, "domain is required");
        // An ordinary error carries none of the additive fields.
        assert!(api.limit.is_none());
        assert!(api.reputation.is_none());
        assert!(api.sent.is_empty());
        assert_eq!(api.sent_count, 0);

        let api = expect_api(api_error(500, b"not json"));
        assert_eq!(api.status_code, 500);
        assert_eq!(api.name, "application_error");
        assert!(api.body.is_none(), "a non-JSON body has nothing to retain");
    }

    /// A plan/quota rejection is a superset of the envelope: without the
    /// `limit` object a caller cannot tell WHICH quota was hit.
    #[test]
    fn api_error_parses_the_plan_limit_object() {
        let api = expect_api(api_error(
            429,
            br#"{"statusCode":429,"name":"daily_quota_exceeded","message":"Daily send limit reached.",
                 "limit":{"kind":"emails_daily","used":100,"limit":100,"requested":3,"remaining":0,
                          "period":"24h","plan":{"id":"free","name":"Free"},
                          "next_plan":{"id":"pro","name":"Pro","amount":1400,"currency":"USD",
                                       "monthly_emails":50000,"daily_emails":2000,"domains":10,
                                       "contacts":10000,"ai_credits":100,"automation_runs":10000},
                          "credits":{"balance":0,"needed":1,"purchasable":true,"unit":1000,
                                     "amount_per_unit_cents":100}}}"#,
        ));
        let limit = api.limit.expect("limit object on a quota error");
        assert_eq!(limit.kind, "emails_daily");
        assert_eq!((limit.used, limit.limit), (100, 100));
        assert_eq!(limit.requested, Some(3));
        assert_eq!(limit.remaining, Some(0));
        assert_eq!(limit.period.as_deref(), Some("24h"));
        assert_eq!(limit.plan.id, "free");
        let next = limit.next_plan.expect("next_plan when one fits");
        assert_eq!((next.id.as_str(), next.amount), ("pro", 1400));
        let credits = limit.credits.expect("credits on an email-quota kind");
        assert!(credits.purchasable);
        assert_eq!(credits.unit, 1000);
        assert!(api.reputation.is_none());
    }

    /// `next_plan` is JSON null when only Enterprise fits — that must read as
    /// `None`, not a zero-priced upgrade.
    #[test]
    fn api_error_plan_limit_handles_null_next_plan() {
        let api = expect_api(api_error(
            402,
            br#"{"statusCode":402,"name":"plan_limit_reached","message":"Domain limit reached.",
                 "limit":{"kind":"domains","used":1,"limit":1,"requested":2,"remaining":0,
                          "plan":{"id":"free","name":"Free"},"next_plan":null}}"#,
        ));
        let limit = api.limit.expect("limit object on a plan error");
        assert_eq!(limit.kind, "domains");
        assert!(limit.next_plan.is_none());
        // Not an email-quota kind: no credits block, no rolling window.
        assert!(limit.credits.is_none());
        assert!(limit.period.is_none());
    }

    #[test]
    fn api_error_parses_the_reputation_object() {
        let api = expect_api(api_error(
            429,
            br#"{"statusCode":429,"name":"reputation_limit_exceeded","message":"Warm-up capacity reached.",
                 "reputation":{"retryable":true,"scope":"domain","status":"warming",
                               "scope_key":"example.com","hourly_limit":50,"daily_limit":500,
                               "hourly_used":50,"daily_used":120,
                               "retry_at":"2026-08-08T10:00:00.000Z",
                               "support_email":"support@senddart.com"}}"#,
        ));
        let rep = api.reputation.expect("reputation object on a gate error");
        assert!(rep.retryable);
        assert_eq!(rep.scope, "domain");
        assert_eq!(rep.scope_key.as_deref(), Some("example.com"));
        assert_eq!(rep.hourly_limit, Some(50));
        assert_eq!(rep.daily_used, Some(120));
        assert!(rep.retry_at.is_some());
        assert!(api.limit.is_none());
    }

    /// A batch that dies part way through names the emails that DID go out.
    #[test]
    fn api_error_parses_partial_batch_sent() {
        let api = expect_api(api_error(
            429,
            br#"{"statusCode":429,"name":"daily_quota_exceeded","message":"Daily send limit reached.",
                 "limit":{"kind":"emails_daily","used":100,"limit":100,
                          "plan":{"id":"free","name":"Free"}},
                 "sent":[{"id":"em_1"},{"id":"em_2"}],"sent_count":2}"#,
        ));
        assert_eq!(api.sent_count, 2);
        let ids: Vec<&str> = api.sent.iter().map(|e| e.id.as_str()).collect();
        assert_eq!(ids, vec!["em_1", "em_2"]);
        assert_eq!(api.limit.expect("limit").kind, "emails_daily");
    }

    /// `sent_count` is derived from `sent` when the server omits it, so it can
    /// always be trusted.
    #[test]
    fn api_error_derives_sent_count_when_absent() {
        let api = expect_api(api_error(
            422,
            br#"{"statusCode":422,"name":"validation_error","message":"bad item",
                 "sent":[{"id":"em_1"}]}"#,
        ));
        assert_eq!(api.sent_count, 1);
    }

    /// Fields this version does not model stay reachable through `body`.
    #[test]
    fn api_error_retains_the_raw_body() {
        let api = expect_api(api_error(
            404,
            br#"{"statusCode":404,"name":"not_found","message":"Email not found.","future_field":"kept"}"#,
        ));
        let body = api.body.expect("JSON body retained");
        assert_eq!(body["future_field"], "kept");
    }

    /// An additive field in a shape this version does not expect must cost the
    /// caller that field only — never the envelope, never the other extras.
    #[test]
    fn api_error_unexpected_extra_shape_keeps_the_envelope() {
        let api = expect_api(api_error(
            422,
            br#"{"statusCode":422,"name":"validation_error","message":"bad item",
                 "limit":"not-an-object","sent":[{"id":"em_1"}]}"#,
        ));
        assert_eq!(api.status_code, 422);
        assert_eq!(api.name, "validation_error");
        assert_eq!(api.message, "bad item");
        assert!(api.limit.is_none(), "an unparseable limit reads as absent");
        assert_eq!(api.sent_count, 1, "a bad `limit` must not drop `sent`");
    }

    #[test]
    fn backoff_is_exponential_and_capped_at_30s() {
        assert_eq!(backoff_delay(0), Duration::from_millis(500));
        assert_eq!(backoff_delay(1), Duration::from_secs(1));
        assert_eq!(backoff_delay(2), Duration::from_secs(2));
        assert_eq!(backoff_delay(3), Duration::from_secs(4));
        // 0.5 * 2^20 far exceeds the cap → clamped to 30s.
        assert_eq!(backoff_delay(20), Duration::from_secs(30));
    }

    #[test]
    fn retry_after_parses_seconds_and_dates_uncapped() {
        use reqwest::header::{HeaderMap, HeaderValue, RETRY_AFTER};

        let parse = |v: &str| {
            let mut h = HeaderMap::new();
            h.insert(RETRY_AFTER, HeaderValue::from_str(v).unwrap());
            parse_retry_after(&h)
        };

        // Integer / decimal seconds.
        assert_eq!(parse("5"), Some(Duration::from_secs(5)));
        assert_eq!(parse("0.5"), Some(Duration::from_millis(500)));
        // Negative is treated as 0; oversized is reported as it is — the
        // retry loop returns the error rather than wait that long.
        assert_eq!(parse("-3"), Some(Duration::ZERO));
        assert_eq!(parse("120"), Some(Duration::from_secs(120)));
        // Unparseable / absent → None (falls back to exponential backoff).
        assert_eq!(parse("soon"), None);
        assert_eq!(parse_retry_after(&HeaderMap::new()), None);

        // HTTP-date in the past → no wait.
        let past = httpdate::fmt_http_date(std::time::UNIX_EPOCH + Duration::from_secs(1));
        assert_eq!(parse(&past), Some(Duration::ZERO));

        // HTTP-date far in the future → the real wait, not a 30s cap.
        let future = httpdate::fmt_http_date(SystemTime::now() + Duration::from_secs(600));
        let wait = parse(&future).expect("a future HTTP-date parses");
        assert!(wait > Duration::from_secs(590) && wait <= Duration::from_secs(600));
    }
}

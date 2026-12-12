//! Shared primitives: the crate error type, pagination, and the common
//! response envelopes used across every resource.

use std::collections::HashMap;
use std::fmt;
use std::time::{Duration, SystemTime};

use serde::Deserialize;
use serde_json::Value;

/// Convenience alias — every service method returns `Result<T, senddart::Error>`.
pub type Result<T> = std::result::Result<T, Error>;

/// A plan identified by id and display name.
#[derive(Debug, Clone, Default, Deserialize)]
#[serde(default)]
pub struct PlanRef {
    pub id: String,
    pub name: String,
}

/// The cheapest plan that would clear a limit, with its allowances. `None` on
/// [`PlanLimitDetail::next_plan`] when only Enterprise fits.
#[derive(Debug, Clone, Default, Deserialize)]
#[serde(default)]
pub struct PlanUpgrade {
    pub id: String,
    pub name: String,
    /// Price in the currency's minor unit (e.g. cents).
    pub amount: i64,
    pub currency: String,
    pub monthly_emails: i64,
    pub daily_emails: i64,
    pub domains: i64,
    pub contacts: i64,
    pub ai_credits: i64,
    pub automation_runs: i64,
}

/// Topping up with prepaid send credits instead of upgrading. Present only for
/// the email-quota kinds.
#[derive(Debug, Clone, Default, Deserialize)]
#[serde(default)]
pub struct LimitCredits {
    pub balance: i64,
    pub needed: i64,
    pub purchasable: bool,
    /// How many emails one credit pack buys.
    pub unit: i64,
    /// Price of one pack, in cents.
    pub amount_per_unit_cents: i64,
}

/// The additive `limit` object on plan and quota rejections —
/// `plan_limit_reached`, `daily_quota_exceeded`, `monthly_quota_exceeded`,
/// `contact_limit_reached`, `ai_credits_exceeded` and
/// `automation_quota_exceeded`. It says WHICH allowance ran out, how much of
/// it was used, and what would clear it.
#[derive(Debug, Clone, Default, Deserialize)]
#[serde(default)]
pub struct PlanLimitDetail {
    /// Which allowance ran out: `emails_daily`, `emails_monthly`, `domains`,
    /// `automation_runs`, `ai_credits`, `contacts` or `campaign_preflight`.
    /// Treat it as an open string — new kinds may appear without an SDK release.
    pub kind: String,
    pub used: i64,
    pub limit: i64,
    /// How much the rejected call asked for.
    pub requested: Option<i64>,
    pub remaining: Option<i64>,
    /// Rolling window the limit is measured over: `"24h"` or `"30d"`. `None`
    /// for kinds that are not windowed (e.g. `domains`).
    pub period: Option<String>,
    pub plan: PlanRef,
    /// The cheapest plan that would fit, or `None` when only Enterprise does.
    pub next_plan: Option<PlanUpgrade>,
    /// The top-up option, present only for email-quota kinds.
    pub credits: Option<LimitCredits>,
}

/// The additive `reputation` object on reputation-gate errors
/// (`reputation_paused`, `reputation_limit_exceeded`, and the platform-wide
/// `sending_service_unavailable`). Everything beyond `retryable` and `scope`
/// is optional.
#[derive(Debug, Clone, Default, Deserialize)]
#[serde(default)]
pub struct ReputationDetail {
    /// Whether waiting and retrying can succeed (a warm-up capacity ceiling)
    /// rather than the send being blocked outright.
    pub retryable: bool,
    /// What was gated: `"tenant"`, `"domain"` or `"platform"`.
    pub scope: String,
    /// The internal reputation state, when reported.
    pub status: Option<String>,
    /// Identifies the gated entity (e.g. the domain).
    pub scope_key: Option<String>,
    pub hourly_limit: Option<i64>,
    pub daily_limit: Option<i64>,
    pub hourly_used: Option<i64>,
    pub daily_used: Option<i64>,
    /// ISO 8601 timestamp for when sending may resume.
    pub retry_at: Option<String>,
    pub support_email: Option<String>,
    /// Why the send was refused — one of [`REPUTATION_REASONS`](crate::REPUTATION_REASONS);
    /// an open string, new reasons may appear.
    pub reason: Option<String>,
    /// `complaints` | `bounces` | `review`; `None` when absent or `null`.
    pub cause: Option<String>,
    /// The sender's warm-up stage, of `max_stage`.
    pub stage: Option<i64>,
    pub max_stage: Option<i64>,
    /// How many recipients the refused call asked for.
    pub requested: Option<i64>,
    /// The window that ran out: `hourly` | `daily`.
    pub limit_window: Option<String>,
    /// The next warm-up stage and what it takes; `None` when absent or `null`.
    pub next_stage: Option<NextStage>,
    /// What lifts the limit: `next_stage` | `window` | `recovery` | `review` | `retry`.
    pub lifted_by: Option<String>,
    /// In words, when the limit lifts.
    pub lifts_when: Option<String>,
}

/// The next warm-up stage, its limits, and what it takes to get there — on
/// [`SendingCapacityScope::next_stage`](crate::SendingCapacityScope::next_stage)
/// and [`ReputationDetail::next_stage`].
#[derive(Debug, Clone, Default, Deserialize)]
#[serde(default)]
pub struct NextStage {
    pub stage: i64,
    pub hourly_limit: i64,
    pub daily_limit: i64,
    /// What the stage needs.
    pub requires: NextStageCounts,
    /// Where the sender is now.
    pub progress: NextStageCounts,
}

/// The sender's age and accepted volume, as required for or reached towards
/// the next warm-up stage.
#[derive(Debug, Clone, Default, PartialEq, Eq, Deserialize)]
#[serde(default)]
pub struct NextStageCounts {
    pub days_since_first_send: i64,
    pub accepted_emails: i64,
}

/// A non-2xx API response, parsed from the standard SendDart error envelope
/// `{ statusCode, name, message }`.
///
/// Branch on [`name`](Self::name) together with
/// [`status_code`](Self::status_code), never on [`message`](Self::message):
/// message text is scrubbed of provider identifiers server-side and is not a
/// stable contract, and some handlers return a status that differs from the
/// name's usual one.
///
/// Some errors are a SUPERSET of the envelope, and those extras are parsed
/// too — each is absent on an ordinary error:
///
/// * [`limit`](Self::limit) — plan/quota rejections say which allowance was hit.
/// * [`reputation`](Self::reputation) — reputation gates say what was paused
///   or throttled.
/// * [`sent`](Self::sent) / [`sent_count`](Self::sent_count) — a
///   `POST /emails/batch` that failed part way through (with or without an
///   `Idempotency-Key`) names the emails that DID go out, so a
///   retry does not send them twice. [`failed_index`](Self::failed_index) and
///   [`errors`](Self::errors) say which email stopped it and which were left
///   out because they could not be mailed.
#[derive(Debug, Clone, Default)]
pub struct ApiError {
    /// Mirrors the HTTP status; falls back to it when the body is unparseable.
    pub status_code: u16,
    /// Machine-readable reason, e.g. `validation_error`. Falls back to
    /// `application_error` when the body carries no name.
    pub name: String,
    pub message: String,
    /// Set on plan/quota errors, else `None`.
    pub limit: Option<PlanLimitDetail>,
    /// Set on reputation-gate errors, else `None`.
    pub reputation: Option<ReputationDetail>,
    /// Emails already delivered before a batch failed part way through. Empty
    /// on every other error.
    pub sent: Vec<IdResponse>,
    /// How many emails went out before a mid-batch failure. Falls back to
    /// `sent.len()` when the server omits the count, so it can always be
    /// trusted; `0` when nothing was sent.
    pub sent_count: u32,
    /// The whole parsed error body, so fields this SDK version does not model
    /// yet stay reachable. `None` when the response was not JSON.
    pub body: Option<Value>,
    /// The error response's HTTP headers, names lower-cased (repeated headers
    /// joined with `", "`). Read them with [`header`](Self::header), or the
    /// rate-limit ones with [`rate_limit`](Self::rate_limit) — most useful on
    /// a `429`.
    pub headers: HashMap<String, String>,
}

impl fmt::Display for ApiError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        let ApiError {
            status_code,
            name,
            message,
            ..
        } = self;
        write!(f, "SendDart API error {status_code} ({name}): {message}")
    }
}

impl ApiError {
    /// Original logical email for an unsuccessful or unconfirmed send.
    pub fn id(&self) -> Option<&str> {
        self.body.as_ref()?.get("id")?.as_str()
    }
    /// Reserved prefix, including sends whose provider outcome is uncertain.
    pub fn reserved(&self) -> Option<Vec<IdResponse>> {
        serde_json::from_value(self.body.as_ref()?.get("reserved")?.clone()).ok()
    }
    /// Number of items never attempted, not the number lacking delivery confirmation.
    pub fn unsent_count(&self) -> Option<u64> {
        self.body.as_ref()?.get("unsent_count")?.as_u64()
    }
    /// On a `POST /emails/batch` that failed part way through: the request
    /// position of the email that stopped it. `None` on every other error.
    pub fn failed_index(&self) -> Option<u64> {
        self.body.as_ref()?.get("failed_index")?.as_u64()
    }
    /// On a `POST /emails/batch` failure: the emails left out because they
    /// could not be mailed, by request position (on a partial failure, and on
    /// the `422` when none could be sent). `None` on every other error, or
    /// when the body's `errors` has another shape.
    pub fn errors(&self) -> Option<Vec<BatchItemError>> {
        serde_json::from_value(self.body.as_ref()?.get("errors")?.clone()).ok()
    }
    /// On a `409 waiting_enrollments` (enabling an automation whose contacts
    /// have waited more than an hour): how many contacts are waiting. Repeat
    /// the update with
    /// [`UpdateAutomationOptions::with_on_waiting`](crate::UpdateAutomationOptions::with_on_waiting).
    /// Not retryable as-is. `None` on every other error.
    pub fn waiting(&self) -> Option<u64> {
        self.body.as_ref()?.get("waiting")?.as_u64()
    }
    /// On a `409 waiting_enrollments`: ISO 8601 time the longest-waiting
    /// contact's next step came due. `None` on every other error (and when
    /// the server reports `null`).
    pub fn oldest(&self) -> Option<&str> {
        self.body.as_ref()?.get("oldest")?.as_str()
    }
    /// One response header by name (case-insensitive).
    pub fn header(&self, name: &str) -> Option<&str> {
        header_value(&self.headers, name)
    }
    /// The `RateLimit-*` / `Retry-After` headers of this error response.
    pub fn rate_limit(&self) -> RateLimit {
        RateLimit::from_headers(&self.headers)
    }
}

fn header_value<'a>(headers: &'a HashMap<String, String>, name: &str) -> Option<&'a str> {
    headers.get(&name.to_ascii_lowercase()).map(String::as_str)
}

/// Turn a `Retry-After` value (seconds — negative read as `0` — or an
/// HTTP-date) into a wait, uncapped. `None` when unparseable.
pub(crate) fn retry_after_wait(raw: &str) -> Option<Duration> {
    let raw = raw.trim();
    if let Ok(secs) = raw.parse::<f64>() {
        if secs.is_finite() {
            return Some(Duration::from_secs_f64(secs.max(0.0)));
        }
    }
    let when = httpdate::parse_http_date(raw).ok()?;
    Some(
        when.duration_since(SystemTime::now())
            .unwrap_or(Duration::ZERO),
    )
}

/// The rate-limit headers of one response. Every field is `None` when the
/// header was absent (only the `/emails` send surface is rate-limited, and
/// `Retry-After` appears only on retryable rejections).
#[derive(Debug, Clone, Default, PartialEq, Eq)]
#[non_exhaustive]
pub struct RateLimit {
    /// `RateLimit-Limit`: requests allowed per window.
    pub limit: Option<u64>,
    /// `RateLimit-Remaining`: requests left in the current window.
    pub remaining: Option<u64>,
    /// `RateLimit-Reset`: seconds until the window resets.
    pub reset: Option<u64>,
    /// `Retry-After`, as a wait (seconds or HTTP-date; not capped, unlike the
    /// client's own retry backoff).
    pub retry_after: Option<Duration>,
}

impl RateLimit {
    pub(crate) fn from_headers(headers: &HashMap<String, String>) -> Self {
        let num = |name: &str| header_value(headers, name)?.trim().parse::<u64>().ok();
        Self {
            limit: num("ratelimit-limit"),
            remaining: num("ratelimit-remaining"),
            reset: num("ratelimit-reset"),
            retry_after: header_value(headers, "retry-after").and_then(retry_after_wait),
        }
    }
}

/// Status and headers of the most recent HTTP response — see
/// [`SendDart::last_response`](crate::SendDart::last_response).
#[derive(Debug, Clone, Default)]
#[non_exhaustive]
pub struct ResponseMeta {
    /// The final HTTP status (after any automatic retries).
    pub status: u16,
    /// Response headers, names lower-cased (repeated headers joined with
    /// `", "`).
    pub headers: HashMap<String, String>,
}

impl ResponseMeta {
    /// One response header by name (case-insensitive).
    pub fn header(&self, name: &str) -> Option<&str> {
        header_value(&self.headers, name)
    }
    /// The `RateLimit-*` / `Retry-After` headers of this response.
    pub fn rate_limit(&self) -> RateLimit {
        RateLimit::from_headers(&self.headers)
    }
}

impl std::error::Error for ApiError {}

/// The unified SDK error.
#[derive(Debug)]
pub enum Error {
    /// The API answered with a non-2xx status. See [`ApiError`] — it carries
    /// the envelope plus the additive `limit` / `reputation` / `sent` fields.
    /// Boxed so `Result<T, Error>` stays cheap to return.
    Api(Box<ApiError>),
    /// A transport-level failure (connection, TLS, timeout, body read).
    Http(reqwest::Error),
    /// The response body could not be decoded as the expected JSON shape.
    Json(serde_json::Error),
}

impl Error {
    /// The [`ApiError`] behind an [`Error::Api`], or `None` for transport and
    /// decode failures.
    ///
    /// ```
    /// # fn handle(err: senddart::Error) {
    /// if let Some(api) = err.api() {
    ///     if let Some(limit) = &api.limit {
    ///         println!("hit the {} cap: {}/{}", limit.kind, limit.used, limit.limit);
    ///     }
    /// }
    /// # }
    /// ```
    pub fn api(&self) -> Option<&ApiError> {
        match self {
            Error::Api(e) => Some(e),
            _ => None,
        }
    }
}

impl fmt::Display for Error {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Error::Api(e) => write!(f, "{e}"),
            Error::Http(e) => write!(f, "HTTP transport error: {e}"),
            Error::Json(e) => write!(f, "failed to decode response JSON: {e}"),
        }
    }
}

impl std::error::Error for Error {
    fn source(&self) -> Option<&(dyn std::error::Error + 'static)> {
        match self {
            Error::Http(e) => Some(e),
            Error::Json(e) => Some(e),
            Error::Api(_) => None,
        }
    }
}

impl From<reqwest::Error> for Error {
    fn from(e: reqwest::Error) -> Self {
        Error::Http(e)
    }
}

impl From<serde_json::Error> for Error {
    fn from(e: serde_json::Error) -> Self {
        Error::Json(e)
    }
}

/// Slim acknowledgement `{ object, id }` returned by several create/update
/// routes (e.g. `templates.create`, `domains.verify`).
#[derive(Debug, Clone, Deserialize)]
pub struct ObjectAck {
    pub object: String,
    pub id: String,
}

/// `{ object, id, name }` naming a resource a call just created (e.g.
/// `campaigns.duplicate`, `campaigns.save_as_template`).
#[derive(Debug, Clone, Deserialize)]
pub struct ObjectRef {
    pub object: String,
    pub id: String,
    pub name: Option<String>,
}

/// One email of a batch that was left out: its position in the request, and
/// why. See [`SendEmailBatchResponse::errors`](crate::SendEmailBatchResponse::errors)
/// and [`ApiError::errors`].
#[derive(Debug, Clone, Deserialize)]
pub struct BatchItemError {
    pub index: u64,
    pub name: String,
    pub message: String,
}

/// Minimal `{ id }` acknowledgement returned by several routes
/// (e.g. `campaigns.create`, `contacts.add_to_segment`).
#[derive(Debug, Clone, Deserialize)]
pub struct IdResponse {
    pub id: String,
}

/// The standard `{ object: 'list', has_more, data }` envelope returned by
/// every `list` endpoint.
///
/// [`has_more`](Self::has_more) is the only trustworthy end-of-collection
/// signal. No list endpoint returns an unbounded collection: a supplied
/// `limit` caps the page at that size, and omitting `limit` where the endpoint
/// allows it caps the page at **1,000** rows. Keep paging with
/// [`PaginationParams::with_after`] while `has_more` is `true`.
#[derive(Debug, Clone, Deserialize)]
pub struct ListResponse<T> {
    pub object: String,
    /// `true` when the collection continues past this page — including when an
    /// unpaginated call was truncated at the 1,000-row ceiling.
    #[serde(default)]
    pub has_more: bool,
    pub data: Vec<T>,
}

/// The standard `{ object, id, deleted: true }` envelope returned by
/// `remove` endpoints.
#[derive(Debug, Clone, Deserialize)]
pub struct RemovedResponse {
    pub object: String,
    pub id: String,
    pub deleted: bool,
}

// Keep public fields and inherent builder methods on each resource's option type.
macro_rules! cursor_builders {
    (forward) => {
        pub fn with_limit(mut self, limit: u32) -> Self {
            self.limit = Some(limit);
            self
        }

        pub fn with_after(mut self, after: impl Into<String>) -> Self {
            self.after = Some(after.into());
            self
        }
    };
    (both) => {
        crate::types::cursor_builders!(forward);
        pub fn with_before(mut self, before: impl Into<String>) -> Self {
            self.before = Some(before.into());
            self
        }
    };
}
pub(crate) use cursor_builders;

pub(crate) fn cursor_query(
    limit: Option<u32>,
    after: Option<&str>,
    before: Option<&str>,
) -> Vec<(&'static str, String)> {
    let mut query = Vec::new();
    if let Some(value) = limit {
        query.push(("limit", value.to_string()));
    }
    if let Some(value) = after {
        query.push(("after", value.to_owned()));
    }
    if let Some(value) = before {
        query.push(("before", value.to_owned()));
    }
    query
}

/// Cursor pagination accepted by most `list` methods, appended as
/// `?limit=&after=&before=`.
///
/// ```
/// use senddart::PaginationParams;
/// let page = PaginationParams::new().with_limit(25).with_after("em_123");
/// ```
#[derive(Debug, Clone, Default)]
pub struct PaginationParams {
    /// Page size. Must be **1–100**; anything outside that range is a
    /// `422 validation_error`. Omitted, some endpoints default to 20 and the
    /// rest answer in one page capped at 1,000 rows (see [`ListResponse`]).
    pub limit: Option<u32>,
    /// Cursor: id of the last item on the previous page.
    pub after: Option<String>,
    /// Cursor: id of the first item on the next page.
    pub before: Option<String>,
}

impl PaginationParams {
    pub fn new() -> Self {
        Self::default()
    }

    crate::types::cursor_builders!(both);

    pub(crate) fn to_query(&self) -> Vec<(&'static str, String)> {
        crate::types::cursor_query(self.limit, self.after.as_deref(), self.before.as_deref())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn pagination_to_query_orders_and_skips_unset() {
        let q = PaginationParams::new()
            .with_limit(10)
            .with_after("a")
            .to_query();
        assert_eq!(
            q,
            vec![("limit", "10".to_string()), ("after", "a".to_string())]
        );
        assert!(PaginationParams::new().to_query().is_empty());
    }
}

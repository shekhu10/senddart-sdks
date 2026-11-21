//! `senddart.api_keys` — list, create, update and revoke API keys.
//!
//! Creating, updating and revoking need a FULL-ACCESS key (or a dashboard
//! session); a sending-access key is refused with `401 restricted_api_key`.
//! See [`ApiKeysSvc`].

use std::sync::Arc;

use reqwest::Method;
use serde::{Deserialize, Serialize};

use crate::client::{page_query, seg, Config};
use crate::services::inboxes::strings;
use crate::types::{ListResponse, PaginationParams, RemovedResponse, Result};

/// What an API key may do.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum ApiKeyPermission {
    FullAccess,
    SendingAccess,
}

/// An API key. `id` is a string-encoded integer on the wire — always treat it
/// as a string.
#[derive(Debug, Clone, Deserialize)]
pub struct ApiKey {
    pub id: String,
    /// Omitted on list rows.
    pub object: Option<String>,
    pub name: String,
    /// Non-secret 8-character display prefix (e.g. `mb_ab12`); `None` for
    /// legacy keys. The full secret is shown once, when the key is created
    /// ([`ApiKeysSvc::create`] or the dashboard).
    pub token: Option<String>,
    /// Derived from the key's scopes.
    pub permission: ApiKeyPermission,
    /// Set when the key is scoped to exactly one sending domain (legacy).
    pub domain_id: Option<String>,
    /// Domains the key is scoped to; `None` when unscoped.
    pub domain_ids: Option<Vec<String>>,
    pub created_at: String,
    /// Last time the key authenticated a request; `None` if never used.
    pub last_used_at: Option<String>,
    /// Requests the key has authenticated since usage counting began.
    #[serde(default)]
    pub total_uses: Option<u64>,
    /// Email of whoever created the key; `None` when not recorded.
    #[serde(default)]
    pub created_by: Option<String>,
}

/// Options for `api_keys.create` (`POST /api-keys`).
#[derive(Debug, Clone, Serialize)]
pub struct CreateApiKeyOptions {
    pub name: String,
    /// Server default: [`ApiKeyPermission::FullAccess`].
    #[serde(skip_serializing_if = "Option::is_none")]
    pub permission: Option<ApiKeyPermission>,
    /// Restrict a sending-access key to one domain (or use `domain_ids`).
    #[serde(skip_serializing_if = "Option::is_none")]
    pub domain_id: Option<String>,
    /// Restrict a sending-access key to these domains. A full-access key
    /// always covers every domain.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub domain_ids: Option<Vec<String>>,
}

impl CreateApiKeyOptions {
    pub fn new(name: impl Into<String>) -> Self {
        Self {
            name: name.into(),
            permission: None,
            domain_id: None,
            domain_ids: None,
        }
    }

    pub fn with_permission(mut self, permission: ApiKeyPermission) -> Self {
        self.permission = Some(permission);
        self
    }

    pub fn with_domain_id(mut self, domain_id: impl Into<String>) -> Self {
        self.domain_id = Some(domain_id.into());
        self
    }

    pub fn with_domain_ids(
        mut self,
        domain_ids: impl IntoIterator<Item = impl Into<String>>,
    ) -> Self {
        self.domain_ids = Some(strings(domain_ids));
        self
    }
}

/// The new key from `api_keys.create`. `token` is the FULL secret, shown
/// only here — store it now.
#[derive(Debug, Clone, Deserialize)]
pub struct CreateApiKeyResponse {
    pub id: String,
    pub object: String,
    pub token: String,
    pub domain_id: Option<String>,
    pub domain_ids: Option<Vec<String>>,
}

/// Options for `api_keys.update` (`PATCH /api-keys/:id`) — metadata only;
/// the secret is immutable. Set at least one field.
#[derive(Debug, Clone, Default, Serialize)]
pub struct UpdateApiKeyOptions {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub name: Option<String>,
    /// Switching to full access clears any domain restriction.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub permission: Option<ApiKeyPermission>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub domain_id: Option<String>,
    /// Replaces the domain restriction; an empty list clears it.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub domain_ids: Option<Vec<String>>,
}

impl UpdateApiKeyOptions {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn with_name(mut self, name: impl Into<String>) -> Self {
        self.name = Some(name.into());
        self
    }

    pub fn with_permission(mut self, permission: ApiKeyPermission) -> Self {
        self.permission = Some(permission);
        self
    }

    pub fn with_domain_id(mut self, domain_id: impl Into<String>) -> Self {
        self.domain_id = Some(domain_id.into());
        self
    }

    pub fn with_domain_ids(
        mut self,
        domain_ids: impl IntoIterator<Item = impl Into<String>>,
    ) -> Self {
        self.domain_ids = Some(strings(domain_ids));
        self
    }
}

/// `senddart.api_keys`.
///
/// [`create`](Self::create), [`update`](Self::update) and
/// [`remove`](Self::remove) need a FULL-ACCESS key (or a dashboard session).
/// A [`ApiKeyPermission::SendingAccess`] key is refused with
/// `401 restricted_api_key`, so a leaked sending key cannot mint itself a
/// replacement, widen its own access or revoke other keys.
///
/// ```no_run
/// # async fn run(senddart: senddart::SendDart) -> senddart::Result<()> {
/// use senddart::{ApiKeyPermission, CreateApiKeyOptions};
///
/// let key = senddart
///     .api_keys
///     .create(
///         CreateApiKeyOptions::new("Production")
///             .with_permission(ApiKeyPermission::SendingAccess)
///             .with_domain_ids(["dom_123"]),
///     )
///     .await?;
/// println!("store this secret now: {}", key.token);
/// # Ok(()) }
/// ```
#[derive(Clone, Debug)]
pub struct ApiKeysSvc {
    config: Arc<Config>,
}

impl ApiKeysSvc {
    pub(crate) fn new(config: Arc<Config>) -> Self {
        Self { config }
    }

    /// List API keys (non-secret prefixes only; revoked keys excluded). With
    /// no pagination params the route answers in one page capped at **1,000**
    /// keys, with `has_more` reporting any truncation. `GET /api-keys`
    pub async fn list(&self, params: Option<PaginationParams>) -> Result<ListResponse<ApiKey>> {
        let req = self
            .config
            .request(Method::GET, "/api-keys")
            .query(&page_query(params.as_ref()));
        self.config.send(req).await
    }

    /// Create an API key (201); the full secret is in the response only.
    /// Needs a full-access key. `POST /api-keys`
    pub async fn create(&self, options: CreateApiKeyOptions) -> Result<CreateApiKeyResponse> {
        let req = self
            .config
            .request(Method::POST, "/api-keys")
            .json(&options);
        self.config.send(req).await
    }

    /// Rename a key or change its permission or domain restriction. Needs a
    /// full-access key. `PATCH /api-keys/:id`
    pub async fn update(&self, key_id: &str, options: UpdateApiKeyOptions) -> Result<ApiKey> {
        let path = format!("/api-keys/{}", seg(key_id));
        let req = self.config.request(Method::PATCH, &path).json(&options);
        self.config.send(req).await
    }

    /// Revoke an API key. Needs a full-access key. `DELETE /api-keys/:id`
    pub async fn remove(&self, key_id: &str) -> Result<RemovedResponse> {
        let path = format!("/api-keys/{}", seg(key_id));
        self.config
            .send(self.config.request(Method::DELETE, &path))
            .await
    }
}

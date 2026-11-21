//! `senddart.suppressions` — the addresses the account will not send to.

use std::sync::Arc;

use reqwest::Method;
use serde::{Deserialize, Serialize};

use crate::client::{seg, Config};
use crate::services::inboxes::strings;
use crate::types::{ListResponse, Result};

/// The most entries one batch add or remove accepts.
pub const SUPPRESSION_BATCH_MAX: usize = 1000;

/// A suppressed address.
#[derive(Debug, Clone, Deserialize)]
pub struct Suppression {
    /// `suppression`.
    pub object: String,
    /// A string-encoded integer.
    pub id: String,
    pub email: String,
    /// `bounce` | `complaint` | `manual` | `unsubscribe`.
    pub origin: String,
    /// The sending domain the row applies to; `None` when account-wide.
    pub domain: Option<String>,
    pub created_at: Option<String>,
}

/// `{ object, id, email, deleted }` — answer of `suppressions.remove`.
#[derive(Debug, Clone, Deserialize)]
pub struct SuppressionRemovedResponse {
    pub object: String,
    pub id: String,
    pub email: String,
    pub deleted: bool,
}

/// Options for `suppressions.create` (`POST /suppressions`).
#[derive(Debug, Clone, Serialize)]
pub struct CreateSuppressionOptions {
    pub email: String,
}

impl CreateSuppressionOptions {
    pub fn new(email: impl Into<String>) -> Self {
        Self {
            email: email.into(),
        }
    }
}

/// Params for `suppressions.list` (newest first).
#[derive(Debug, Clone, Default)]
pub struct ListSuppressionsParams {
    pub limit: Option<u32>,
    /// Suppression id cursor.
    pub after: Option<String>,
    /// Suppression id cursor.
    pub before: Option<String>,
    /// `bounce` | `complaint` | `manual` | `unsubscribe`.
    pub origin: Option<String>,
    /// Matches the address.
    pub search: Option<String>,
    /// ISO 8601.
    pub created_after: Option<String>,
    /// ISO 8601.
    pub created_before: Option<String>,
}

impl ListSuppressionsParams {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn with_limit(mut self, limit: u32) -> Self {
        self.limit = Some(limit);
        self
    }

    pub fn with_after(mut self, after: impl Into<String>) -> Self {
        self.after = Some(after.into());
        self
    }

    pub fn with_before(mut self, before: impl Into<String>) -> Self {
        self.before = Some(before.into());
        self
    }

    pub fn with_origin(mut self, origin: impl Into<String>) -> Self {
        self.origin = Some(origin.into());
        self
    }

    pub fn with_search(mut self, search: impl Into<String>) -> Self {
        self.search = Some(search.into());
        self
    }

    pub fn with_created_after(mut self, created_after: impl Into<String>) -> Self {
        self.created_after = Some(created_after.into());
        self
    }

    pub fn with_created_before(mut self, created_before: impl Into<String>) -> Self {
        self.created_before = Some(created_before.into());
        self
    }

    pub(crate) fn to_query(&self) -> Vec<(&'static str, String)> {
        let mut q = Vec::new();
        if let Some(limit) = self.limit {
            q.push(("limit", limit.to_string()));
        }
        for (key, value) in [
            ("after", &self.after),
            ("before", &self.before),
            ("origin", &self.origin),
            ("search", &self.search),
            ("created_after", &self.created_after),
            ("created_before", &self.created_before),
        ] {
            if let Some(v) = value {
                q.push((key, v.clone()));
            }
        }
        q
    }
}

/// Options for `suppressions.batch_add` — up to [`SUPPRESSION_BATCH_MAX`]
/// addresses.
#[derive(Debug, Clone, Serialize)]
pub struct BatchAddSuppressionsOptions {
    pub emails: Vec<String>,
}

impl BatchAddSuppressionsOptions {
    pub fn new(emails: impl IntoIterator<Item = impl Into<String>>) -> Self {
        Self {
            emails: strings(emails),
        }
    }
}

/// An address a batch add did not write, and why.
#[derive(Debug, Clone, Deserialize)]
pub struct SkippedSuppression {
    pub email: String,
    /// `invalid` | `duplicate` | `already_listed`.
    pub reason: String,
}

/// Answer of `suppressions.batch_add`.
#[derive(Debug, Clone, Deserialize)]
pub struct BatchAddSuppressionsResponse {
    pub object: String,
    pub data: Vec<Suppression>,
    #[serde(default)]
    pub skipped: Vec<SkippedSuppression>,
}

/// Options for `suppressions.batch_remove`: addresses (every row for each is
/// removed) and/or ids, at most [`SUPPRESSION_BATCH_MAX`] entries in all.
#[derive(Debug, Clone, Serialize)]
pub struct BatchRemoveSuppressionsOptions {
    #[serde(skip_serializing_if = "Vec::is_empty")]
    pub emails: Vec<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub ids: Option<Vec<String>>,
}

impl BatchRemoveSuppressionsOptions {
    /// Remove these addresses. Pass an empty list to remove by id only.
    pub fn new(emails: impl IntoIterator<Item = impl Into<String>>) -> Self {
        Self {
            emails: strings(emails),
            ids: None,
        }
    }

    /// Also remove these suppression ids.
    pub fn with_ids(mut self, ids: impl IntoIterator<Item = impl Into<String>>) -> Self {
        self.ids = Some(strings(ids));
        self
    }
}

/// Answer of `suppressions.batch_remove`: the rows removed.
#[derive(Debug, Clone, Deserialize)]
pub struct BatchRemoveSuppressionsResponse {
    pub object: String,
    pub data: Vec<Suppression>,
}

/// `senddart.suppressions`.
#[derive(Clone, Debug)]
pub struct SuppressionsSvc {
    config: Arc<Config>,
}

impl SuppressionsSvc {
    pub(crate) fn new(config: Arc<Config>) -> Self {
        Self { config }
    }

    /// Add one address (origin `manual`). An address already listed answers
    /// the existing row (200 instead of 201). `POST /suppressions`
    pub async fn create(&self, options: CreateSuppressionOptions) -> Result<Suppression> {
        let req = self
            .config
            .request(Method::POST, "/suppressions")
            .json(&options);
        self.config.send(req).await
    }

    /// The suppression list, newest first. `GET /suppressions`
    pub async fn list(
        &self,
        params: Option<ListSuppressionsParams>,
    ) -> Result<ListResponse<Suppression>> {
        let query = params.map(|p| p.to_query()).unwrap_or_default();
        let req = self
            .config
            .request(Method::GET, "/suppressions")
            .query(&query);
        self.config.send(req).await
    }

    /// One suppression, by id or by address (the account-wide row first).
    /// `GET /suppressions/:id_or_email`
    pub async fn get(&self, id_or_email: &str) -> Result<Suppression> {
        let path = format!("/suppressions/{}", seg(id_or_email));
        self.config
            .send(self.config.request(Method::GET, &path))
            .await
    }

    /// Remove a suppression; by address it removes every row for it.
    /// `DELETE /suppressions/:id_or_email`
    pub async fn remove(&self, id_or_email: &str) -> Result<SuppressionRemovedResponse> {
        let path = format!("/suppressions/{}", seg(id_or_email));
        self.config
            .send(self.config.request(Method::DELETE, &path))
            .await
    }

    /// Add up to 1,000 addresses. `POST /suppressions/batch/add`
    pub async fn batch_add(
        &self,
        options: BatchAddSuppressionsOptions,
    ) -> Result<BatchAddSuppressionsResponse> {
        let req = self
            .config
            .request(Method::POST, "/suppressions/batch/add")
            .json(&options);
        self.config.send(req).await
    }

    /// Remove up to 1,000 suppressions. `POST /suppressions/batch/remove`
    pub async fn batch_remove(
        &self,
        options: BatchRemoveSuppressionsOptions,
    ) -> Result<BatchRemoveSuppressionsResponse> {
        let req = self
            .config
            .request(Method::POST, "/suppressions/batch/remove")
            .json(&options);
        self.config.send(req).await
    }
}

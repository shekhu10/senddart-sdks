//! `senddart.reputation` — the account's and each domain's sending capacity.

use std::sync::Arc;

use reqwest::Method;
use serde::Deserialize;

use crate::client::Config;
use crate::types::{NextStage, Result};

/// Known [`SendingCapacityScope::status`] values. Treat the field as an open
/// string — new states may appear without an SDK release.
pub const SENDING_CAPACITY_STATUSES: &[&str] =
    &["healthy", "watch", "throttled", "paused", "blocked"];

/// Known `reason` values on [`SendingCapacityScope`] and
/// [`ReputationDetail`](crate::ReputationDetail). An open string.
pub const REPUTATION_REASONS: &[&str] = &[
    "warming_up",
    "top_stage",
    "complaint_throttle",
    "bounce_throttle",
    "review_throttle",
    "paused",
    "blocked",
    "platform_safety",
    "domain_unavailable",
    "duplicate_send",
];

/// Known `cause` values (why a limit is reduced). An open string.
pub const REPUTATION_CAUSES: &[&str] = &["complaints", "bounces", "review"];

/// Known `lifted_by` values (what lifts a limit). An open string.
pub const REPUTATION_LIFTED_BY: &[&str] = &["next_stage", "window", "recovery", "review", "retry"];

/// One rolling window (the last 60 minutes or the last 24 hours). `limit` and
/// `remaining` are `None` when no limit applies; `limit` is `0` while sending
/// is paused or blocked.
#[derive(Debug, Clone, Deserialize)]
pub struct CapacityWindow {
    pub limit: Option<u64>,
    #[serde(default)]
    pub used: u64,
    pub remaining: Option<u64>,
    /// ISO 8601 time the oldest send leaves the window (room starts to free
    /// up); `None` when the window is empty.
    pub resets_at: Option<String>,
}

/// The sending capacity of the account or of one sending domain.
#[derive(Debug, Clone, Deserialize)]
pub struct SendingCapacityScope {
    /// `account` | `domain`.
    pub scope: String,
    /// Set only when `scope` is `domain`.
    pub domain_id: Option<String>,
    pub domain_name: Option<String>,
    pub domain_key: Option<String>,
    /// One of [`SENDING_CAPACITY_STATUSES`].
    pub status: String,
    /// Plain words, e.g. `Warming up`, `Limited`, `No limit`.
    pub label: String,
    pub summary: String,
    /// One of [`REPUTATION_REASONS`]; `None` when no limit applies.
    pub reason: Option<String>,
    /// One of [`REPUTATION_CAUSES`]; `None` when the limit is not reduced by
    /// feedback.
    pub cause: Option<String>,
    /// The warm-up stage (`0` before the first send), of `max_stage`.
    #[serde(default)]
    pub stage: i64,
    #[serde(default)]
    pub max_stage: i64,
    /// `false` while sending is paused or blocked.
    pub sending: bool,
    pub hourly: CapacityWindow,
    pub daily: CapacityWindow,
    /// Set only while warming up.
    pub next_stage: Option<NextStage>,
    /// One of [`REPUTATION_LIFTED_BY`]; `None` when no limit applies.
    pub lifted_by: Option<String>,
    /// In words, when the limit lifts; `None` when no limit applies.
    pub lifts_when: Option<String>,
    /// ISO 8601 time of the first send; `None` before it.
    pub first_send_at: Option<String>,
}

/// `GET /reputation` — the account's and each sending domain's warm-up stage,
/// hourly and daily limits, and what lifts them.
#[derive(Debug, Clone, Deserialize)]
pub struct SendingCapacity {
    /// `sending_capacity`.
    pub object: String,
    pub account: SendingCapacityScope,
    #[serde(default)]
    pub domains: Vec<SendingCapacityScope>,
    pub support_email: String,
}

/// `senddart.reputation`.
#[derive(Clone, Debug)]
pub struct ReputationSvc {
    config: Arc<Config>,
}

impl ReputationSvc {
    pub(crate) fn new(config: Arc<Config>) -> Self {
        Self { config }
    }

    /// The account's sending capacity (any key that can read). `GET /reputation`
    pub async fn get(&self) -> Result<SendingCapacity> {
        self.config
            .send(self.config.request(Method::GET, "/reputation"))
            .await
    }
}

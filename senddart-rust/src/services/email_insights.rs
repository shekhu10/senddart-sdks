//! `emails.metrics` and `emails.share` — counters over a window of UTC days,
//! and a public read-only link to one sent email.

use reqwest::Method;
use serde::Deserialize;

use crate::client::seg;
use crate::services::emails::EmailsSvc;
use crate::types::Result;

/// The widest window `emails.metrics` accepts, in days.
pub const EMAIL_METRICS_MAX_DAYS: u32 = 92;

/// Params for `emails.metrics`; every field is optional (default window: the
/// last 7 UTC days, one total row).
#[derive(Debug, Clone, Default)]
pub struct EmailMetricsParams {
    /// `YYYY-MM-DD`, inclusive.
    pub start_date: Option<String>,
    /// `YYYY-MM-DD`, inclusive.
    pub end_date: Option<String>,
    /// Comma-separated `period`, `domain`, `campaign` (`broadcast` = campaign).
    pub dimensions: Option<String>,
    /// Comma-separated domain ids.
    pub domain_id: Option<String>,
    /// Comma-separated campaign ids.
    pub campaign_id: Option<String>,
}

impl EmailMetricsParams {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn with_start_date(mut self, start_date: impl Into<String>) -> Self {
        self.start_date = Some(start_date.into());
        self
    }

    pub fn with_end_date(mut self, end_date: impl Into<String>) -> Self {
        self.end_date = Some(end_date.into());
        self
    }

    pub fn with_dimensions(mut self, dimensions: impl Into<String>) -> Self {
        self.dimensions = Some(dimensions.into());
        self
    }

    pub fn with_domain_id(mut self, domain_id: impl Into<String>) -> Self {
        self.domain_id = Some(domain_id.into());
        self
    }

    pub fn with_campaign_id(mut self, campaign_id: impl Into<String>) -> Self {
        self.campaign_id = Some(campaign_id.into());
        self
    }

    pub(crate) fn to_query(&self) -> Vec<(&'static str, String)> {
        [
            ("start_date", &self.start_date),
            ("end_date", &self.end_date),
            ("dimensions", &self.dimensions),
            ("domain_id", &self.domain_id),
            ("campaign_id", &self.campaign_id),
        ]
        .into_iter()
        .filter_map(|(k, v)| v.clone().map(|v| (k, v)))
        .collect()
    }
}

/// One row of counters. `period`, `domain_id` and `campaign_id` are set only
/// for the dimensions asked for (and are `None` for mail without one).
#[derive(Debug, Clone, Deserialize)]
pub struct EmailMetricsRow {
    pub period: Option<String>,
    pub domain_id: Option<String>,
    pub campaign_id: Option<String>,
    #[serde(default)]
    pub sent: u64,
    #[serde(default)]
    pub delivered: u64,
    #[serde(default)]
    pub delivery_delayed: u64,
    #[serde(default)]
    pub opened: u64,
    #[serde(default)]
    pub clicked: u64,
    #[serde(default)]
    pub bounced: u64,
    #[serde(default)]
    pub complained: u64,
    #[serde(default)]
    pub failed: u64,
}

/// Answer of `emails.metrics`.
#[derive(Debug, Clone, Deserialize)]
pub struct EmailMetrics {
    /// `list`.
    pub object: String,
    pub start_date: String,
    pub end_date: String,
    #[serde(default)]
    pub dimensions: Vec<String>,
    pub data: Vec<EmailMetricsRow>,
}

/// A public, read-only link to one sent email.
#[derive(Debug, Clone, Deserialize)]
pub struct EmailShare {
    /// `email_share`.
    pub object: String,
    pub email_id: String,
    /// Returned only here; only a hash of its token is stored.
    pub url: String,
    /// 48 hours after creation.
    pub expires_at: String,
}

impl EmailsSvc {
    /// Counts of what happened to the account's email in a window of UTC
    /// days, optionally split by day, domain and campaign.
    /// `GET /emails/metrics`
    pub async fn metrics(&self, params: EmailMetricsParams) -> Result<EmailMetrics> {
        let req = self
            .config
            .request(Method::GET, "/emails/metrics")
            .query(&params.to_query());
        self.config.send(req).await
    }

    /// Create the public, read-only link to one sent email, valid 48 hours;
    /// a new link revokes the previous one. Needs a full-access key.
    /// `POST /emails/:id/share`
    pub async fn share(&self, email_id: &str) -> Result<EmailShare> {
        let path = format!("/emails/{}/share", seg(email_id));
        self.config
            .send(self.config.request(Method::POST, &path))
            .await
    }
}

//! `campaigns.recipients` / `campaigns.clicked_links`,
//! `campaigns.retry_followup` and `automations.cancel_run`.

use reqwest::Method;
use serde::Deserialize;

use crate::client::seg;
use crate::services::automations::AutomationsSvc;
use crate::services::campaigns::CampaignsSvc;
use crate::types::{ListResponse, Result};

/// One person a campaign went to.
#[derive(Debug, Clone, Deserialize)]
pub struct CampaignRecipient {
    /// `campaign_recipient`.
    pub object: String,
    /// Row id; pass the last one to `with_after` for the next page.
    pub id: String,
    pub email: String,
    pub contact_id: Option<String>,
    pub status: String,
    pub sent_at: Option<String>,
    pub opened_at: Option<String>,
    pub clicked_at: Option<String>,
    #[serde(default)]
    pub open_count: u64,
    #[serde(default)]
    pub click_count: u64,
}

/// A tracked link with its click total.
#[derive(Debug, Clone, Deserialize)]
pub struct CampaignLink {
    /// `campaign_link`.
    pub object: String,
    pub url: String,
    #[serde(default)]
    pub clicks: u64,
}

/// Params for `campaigns.recipients`.
#[derive(Debug, Clone, Default)]
pub struct ListCampaignRecipientsParams {
    /// `delivered` | `opened` | `clicked` | `bounced` | `complained` |
    /// `failed` | `suppressed`.
    pub recipient_type: Option<String>,
    /// 1–100 (default 20).
    pub limit: Option<u32>,
    /// The `id` of the last recipient of the previous page.
    pub after: Option<String>,
}

impl ListCampaignRecipientsParams {
    pub fn new() -> Self {
        Self::default()
    }

    /// Keep one outcome (sent as `type`).
    pub fn with_type(mut self, recipient_type: impl Into<String>) -> Self {
        self.recipient_type = Some(recipient_type.into());
        self
    }

    pub fn with_limit(mut self, limit: u32) -> Self {
        self.limit = Some(limit);
        self
    }

    pub fn with_after(mut self, after: impl Into<String>) -> Self {
        self.after = Some(after.into());
        self
    }

    pub(crate) fn to_query(&self) -> Vec<(&'static str, String)> {
        let mut q = Vec::new();
        if let Some(t) = &self.recipient_type {
            q.push(("type", t.clone()));
        }
        if let Some(limit) = self.limit {
            q.push(("limit", limit.to_string()));
        }
        if let Some(after) = &self.after {
            q.push(("after", after.clone()));
        }
        q
    }
}

/// Answer of `automations.cancel_run`.
#[derive(Debug, Clone, Deserialize)]
pub struct AutomationRunCancelResult {
    /// `automation_run`.
    pub object: String,
    pub id: String,
    pub automation_id: String,
    /// `cancelled`, or the run's own status when it had already finished.
    pub status: String,
    pub cancelled: bool,
}

impl CampaignsSvc {
    /// One page of the people a campaign went to, oldest first. Marketing
    /// analytics (billing-v2 plans). `GET /campaigns/:id/recipients`
    pub async fn recipients(
        &self,
        campaign_id: &str,
        params: Option<ListCampaignRecipientsParams>,
    ) -> Result<ListResponse<CampaignRecipient>> {
        let path = format!("/campaigns/{}/recipients", seg(campaign_id));
        let query = params.map(|p| p.to_query()).unwrap_or_default();
        let req = self.config.request(Method::GET, &path).query(&query);
        self.config.send(req).await
    }

    /// Tracked links with their click totals, most-clicked first (the
    /// server's default of 50). `GET /campaigns/:id/clicked-links`
    pub async fn clicked_links(&self, campaign_id: &str) -> Result<ListResponse<CampaignLink>> {
        self.clicked_links_inner(campaign_id, None).await
    }

    /// Like [`clicked_links`](Self::clicked_links), up to `limit` (1–100) links.
    pub async fn clicked_links_with_limit(
        &self,
        campaign_id: &str,
        limit: u32,
    ) -> Result<ListResponse<CampaignLink>> {
        self.clicked_links_inner(campaign_id, Some(limit)).await
    }

    async fn clicked_links_inner(
        &self,
        campaign_id: &str,
        limit: Option<u32>,
    ) -> Result<ListResponse<CampaignLink>> {
        let path = format!("/campaigns/{}/clicked-links", seg(campaign_id));
        let mut req = self.config.request(Method::GET, &path);
        if let Some(limit) = limit {
            req = req.query(&[("limit", limit.to_string())]);
        }
        self.config.send(req).await
    }

    /// Send a `failed` follow-up again, once the cause of its failure is
    /// fixed, to the recipients it has not reached (nobody gets it twice).
    /// Works for inline and managed follow-ups; write + send scope. A `409
    /// validation_error` when it is not failed, nothing is left, or the
    /// campaign can no longer send follow-ups; `422` when the From domain is
    /// not verified or it needs opens with open tracking off. It takes no
    /// idempotency key: after a timeout, check `get` before calling again.
    /// `POST /campaigns/:id/followups/:followup_id/retry`
    pub async fn retry_followup(
        &self,
        campaign_id: &str,
        followup_id: &str,
    ) -> Result<CampaignFollowupRetried> {
        let path = format!(
            "/campaigns/{}/followups/{}/retry",
            seg(campaign_id),
            seg(followup_id)
        );
        self.config
            .send(self.config.request(Method::POST, &path))
            .await
    }
}

/// `{ object: 'campaign_followup', id, status }` returned by
/// `campaigns.retry_followup`.
#[derive(Debug, Clone, Deserialize)]
pub struct CampaignFollowupRetried {
    pub object: String,
    pub id: String,
    /// The follow-up's new status: `scheduled`, or `active` for an automatic one.
    pub status: String,
}

impl AutomationsSvc {
    /// Stop one running run: the contact leaves the flow at the step it was
    /// on. A finished run is returned unchanged (`cancelled: false`).
    /// `POST /automations/:id/runs/:run_id/cancel`
    pub async fn cancel_run(
        &self,
        automation_id: &str,
        run_id: &str,
    ) -> Result<AutomationRunCancelResult> {
        let path = format!(
            "/automations/{}/runs/{}/cancel",
            seg(automation_id),
            seg(run_id)
        );
        self.config
            .send(self.config.request(Method::POST, &path))
            .await
    }
}

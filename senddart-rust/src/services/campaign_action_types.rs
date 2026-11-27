//! Option and response types for the per-campaign actions on
//! `senddart.campaigns`: test sends, continuing a paused send, bounced-contact
//! cleanup, send batches, and managed follow-ups.

use serde::{Deserialize, Serialize};

/// `{ object: 'email', id, to }` returned by `campaigns.test`.
#[derive(Debug, Clone, Deserialize)]
pub struct CampaignTestSend {
    pub object: String,
    pub id: String,
    /// The addresses the test went to.
    #[serde(default)]
    pub to: Vec<String>,
}

/// The whole answer of `POST /campaigns/:id/send`, returned by
/// `campaigns.send_detailed`. Only `id` is always present; read the rest
/// defensively.
#[derive(Debug, Clone, Deserialize)]
pub struct CampaignSendResult {
    /// The campaign id.
    pub id: String,
    /// `queued` (sending has started) or `scheduled`.
    #[serde(default)]
    pub status: Option<String>,
    /// When it will go out (ISO 8601); `None` for a send that starts now.
    #[serde(default)]
    pub scheduled_at: Option<String>,
    /// How many recipients this send covers.
    #[serde(default)]
    pub recipients: Option<u64>,
    /// Manual batch (`recipient_limit`): the batch's id — its progress is in
    /// `campaigns.batches`.
    #[serde(default)]
    pub batch_id: Option<String>,
    /// Manual batch: how many recipients were selected — at most
    /// `recipient_limit`, fewer when fewer remained.
    #[serde(default)]
    pub selected_count: Option<u64>,
}

/// `{ id, status: 'queued', remaining }` returned by
/// `campaigns.continue_sending`.
#[derive(Debug, Clone, Deserialize)]
pub struct CampaignContinueResult {
    pub id: String,
    /// `queued` once the remaining recipients are handed back to the sender.
    pub status: String,
    /// Recipients still to be sent.
    #[serde(default)]
    pub remaining: u64,
}

/// Contacts in a campaign's audience that have bounced
/// (`GET /campaigns/:id/bounced-contacts`).
#[derive(Debug, Clone, Deserialize)]
pub struct CampaignBouncedContacts {
    #[serde(default)]
    pub count: u64,
    /// Up to 25 of the bounced addresses.
    #[serde(default)]
    pub sample: Vec<String>,
    /// 64-hex fingerprint of this list. Pass it to
    /// `campaigns.remove_bounced_contacts`; if the list changed in between,
    /// the removal answers `409 validation_error` — fetch again.
    pub version: String,
}

/// `{ removed }` returned by `campaigns.remove_bounced_contacts`.
#[derive(Debug, Clone, Deserialize)]
pub struct CampaignBouncedContactsRemoved {
    #[serde(default)]
    pub removed: u64,
}

/// One send batch of a campaign.
#[derive(Debug, Clone, Deserialize)]
pub struct CampaignBatch {
    pub id: String,
    #[serde(default)]
    pub requested_count: u64,
    #[serde(default)]
    pub selected_count: u64,
    pub created_at: Option<String>,
    #[serde(default)]
    pub attempted_count: u64,
    #[serde(default)]
    pub sent_count: u64,
    #[serde(default)]
    pub failed_count: u64,
}

/// A campaign's send batches (`GET /campaigns/:id/batches`), newest first,
/// at most 100. NOT a paginated list — there is no `object` / `has_more`.
#[derive(Debug, Clone, Deserialize)]
pub struct CampaignBatches {
    /// Audience members not yet sent to.
    #[serde(default)]
    pub remaining_count: u64,
    pub current_batch_id: Option<String>,
    /// Whether another batch may be sent now.
    #[serde(default)]
    pub can_send: bool,
    /// `false` when recipient history predates batch tracking.
    #[serde(default)]
    pub history_complete: bool,
    /// `true` while the campaign is sending or scheduled.
    #[serde(default)]
    pub in_progress: bool,
    #[serde(default)]
    pub data: Vec<CampaignBatch>,
}

/// Who a managed follow-up goes to: recipients of the campaign whose email
/// was delivered / opened / clicked / replied to.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum ManagedFollowupCondition {
    Delivered,
    Opened,
    Clicked,
    Replied,
}

/// Body for `campaigns.create_followup` (`POST /campaigns/:id/followups`).
/// The campaign must be `sending` or `sent`, and may have at most 5 active
/// follow-ups.
#[derive(Debug, Clone, Serialize)]
pub struct CampaignFollowupOptions {
    pub condition: ManagedFollowupCondition,
    /// Whole days to wait (0–7).
    pub delay_days: u8,
    /// Extra hours to wait (0–23).
    pub delay_hours: u8,
    /// REQUIRED body.
    pub html: String,
    /// Omitted (or empty) reuses the campaign subject.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub subject: Option<String>,
    /// Also send to recipients who qualify later, not just those who
    /// qualify when the follow-up is created.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub auto_followup: Option<bool>,
}

impl CampaignFollowupOptions {
    pub fn new(
        condition: ManagedFollowupCondition,
        delay_days: u8,
        delay_hours: u8,
        html: impl Into<String>,
    ) -> Self {
        Self {
            condition,
            delay_days,
            delay_hours,
            html: html.into(),
            subject: None,
            auto_followup: None,
        }
    }

    pub fn with_subject(mut self, subject: impl Into<String>) -> Self {
        self.subject = Some(subject.into());
        self
    }

    pub fn with_auto_followup(mut self, auto_followup: bool) -> Self {
        self.auto_followup = Some(auto_followup);
        self
    }
}

/// Body for `campaigns.update_followup`
/// (`PATCH /campaigns/:id/followups/:followup_id`): the FULL follow-up again
/// (validated exactly like create), plus `resend_previously_sent`.
#[derive(Debug, Clone, Serialize)]
pub struct UpdateCampaignFollowupOptions {
    #[serde(flatten)]
    pub followup: CampaignFollowupOptions,
    /// Send the edited follow-up again to recipients who already received it.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub resend_previously_sent: Option<bool>,
}

impl UpdateCampaignFollowupOptions {
    pub fn new(followup: CampaignFollowupOptions) -> Self {
        Self {
            followup,
            resend_previously_sent: None,
        }
    }

    pub fn with_resend_previously_sent(mut self, resend: bool) -> Self {
        self.resend_previously_sent = Some(resend);
        self
    }
}

impl From<CampaignFollowupOptions> for UpdateCampaignFollowupOptions {
    fn from(followup: CampaignFollowupOptions) -> Self {
        Self::new(followup)
    }
}

/// `{ object: 'campaign_followup', id, recipients }` returned by
/// `campaigns.create_followup` / `campaigns.update_followup`.
#[derive(Debug, Clone, Deserialize)]
pub struct CampaignFollowupWriteResult {
    pub object: String,
    pub id: String,
    /// Recipients the follow-up currently targets.
    #[serde(default)]
    pub recipients: u64,
}

/// `{ object: 'campaign_followup', id, canceled: true }` returned by
/// `campaigns.remove_followup` — it cancels the follow-up rather than
/// hard-deleting it.
#[derive(Debug, Clone, Deserialize)]
pub struct CampaignFollowupCanceled {
    pub object: String,
    pub id: String,
    #[serde(default)]
    pub canceled: bool,
}

/// Per-recipient delivery state of a managed follow-up.
#[derive(Debug, Clone, Default, Deserialize)]
#[serde(default)]
pub struct CampaignFollowupDeliveryCounts {
    pub pending: u64,
    pub sending: u64,
    pub sent: u64,
    pub failed: u64,
    pub canceled: u64,
}

/// A managed follow-up (`GET /campaigns/:id/followups/:followup_id`).
#[derive(Debug, Clone, Deserialize)]
pub struct CampaignFollowupDetail {
    pub object: String,
    pub id: String,
    /// `delivered` | `opened` | `clicked` | `replied`.
    pub condition: String,
    /// Legacy natural-language delay, when stored.
    pub delay: Option<String>,
    pub subject: Option<String>,
    pub html: Option<String>,
    pub status: String,
    pub run_at: Option<String>,
    #[serde(default)]
    pub sent_count: u64,
    pub created_at: Option<String>,
    pub updated_at: Option<String>,
    /// `manual` | `auto`.
    #[serde(default)]
    pub mode: String,
    #[serde(default)]
    pub auto_followup: bool,
    pub delay_days: Option<u32>,
    pub delay_hours: Option<u32>,
    #[serde(default)]
    pub content_version: u64,
    #[serde(default)]
    pub active: bool,
    #[serde(default)]
    pub delivery_counts: CampaignFollowupDeliveryCounts,
    /// Raw counters behind `delivery_counts` (optional).
    pub pending_count: Option<u64>,
    pub sending_count: Option<u64>,
    /// Raw counter behind `delivery_counts.sent`.
    pub delivered_count: Option<u64>,
    pub failed_count: Option<u64>,
    pub canceled_count: Option<u64>,
}

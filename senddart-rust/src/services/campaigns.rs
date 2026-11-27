//! `senddart.campaigns` — DOMAIN-REQUIRED bulk sends to a domain's contact
//! pool (optionally scoped to a segment and/or gated by a topic), with A/B
//! tests, follow-ups, and recurrence. Types live in
//! [`super::campaign_types`].

use std::sync::Arc;

use reqwest::Method;
use serde_json::json;

use crate::client::{page_query, seg, Config};
use crate::services::campaign_action_types::{
    CampaignBatches, CampaignBouncedContacts, CampaignBouncedContactsRemoved,
    CampaignContinueResult, CampaignFollowupCanceled, CampaignFollowupDetail,
    CampaignFollowupOptions, CampaignFollowupWriteResult, CampaignSendResult, CampaignTestSend,
    UpdateCampaignFollowupOptions,
};
use crate::services::campaign_types::{
    Campaign, CampaignAbResult, CampaignEngagement, CampaignListItem, CampaignStats,
    CreateCampaignOptions, SendCampaignOptions, UpdateCampaignOptions,
};
use crate::types::{
    IdResponse, ListResponse, ObjectRef, PaginationParams, RemovedResponse, Result,
};

/// `senddart.campaigns`.
#[derive(Clone, Debug)]
pub struct CampaignsSvc {
    pub(crate) config: Arc<Config>,
}

impl CampaignsSvc {
    pub(crate) fn new(config: Arc<Config>) -> Self {
        Self { config }
    }

    /// Create a campaign (`domain` required). Returns `{ id }`.
    /// `POST /campaigns`
    pub async fn create(&self, options: CreateCampaignOptions) -> Result<IdResponse> {
        self.create_inner(options, None).await
    }

    /// Like [`create`](Self::create), with an `Idempotency-Key` header (1–255
    /// characters after trimming, as on `POST /emails`): a repeat with the
    /// same key and body gets the first answer back instead of a second
    /// campaign — and, with `with_send(true)`, a second send to the audience.
    pub async fn create_with_idempotency_key(
        &self,
        options: CreateCampaignOptions,
        idempotency_key: &str,
    ) -> Result<IdResponse> {
        self.create_inner(options, Some(idempotency_key)).await
    }

    async fn create_inner(
        &self,
        options: CreateCampaignOptions,
        key: Option<&str>,
    ) -> Result<IdResponse> {
        let mut req = self
            .config
            .request(Method::POST, "/campaigns")
            .json(&options);
        if let Some(key) = key {
            req = req.header("Idempotency-Key", key);
        }
        self.config.send(req).await
    }

    /// Retrieve a campaign (includes statistics). `GET /campaigns/:id`
    pub async fn get(&self, campaign_id: &str) -> Result<Campaign> {
        let path = format!("/campaigns/{}", seg(campaign_id));
        self.config
            .send(self.config.request(Method::GET, &path))
            .await
    }

    /// List campaigns — trimmed [`CampaignListItem`] rows, with no bodies,
    /// follow-ups, recurrence or statistics. Use [`get`](Self::get) for those.
    /// `GET /campaigns`
    pub async fn list(
        &self,
        params: Option<PaginationParams>,
    ) -> Result<ListResponse<CampaignListItem>> {
        let req = self
            .config
            .request(Method::GET, "/campaigns")
            .query(&page_query(params.as_ref()));
        self.config.send(req).await
    }

    /// Update a campaign. Returns `{ id }`. A rename alone
    /// (`UpdateCampaignOptions::new().with_name(..)`) is accepted in any
    /// status; every other change still requires a draft.
    /// `PATCH /campaigns/:id`
    pub async fn update(
        &self,
        campaign_id: &str,
        options: UpdateCampaignOptions,
    ) -> Result<IdResponse> {
        let path = format!("/campaigns/{}", seg(campaign_id));
        self.config
            .send(self.config.request(Method::PATCH, &path).json(&options))
            .await
    }

    /// Send now, or schedule with `scheduled_at`. For the optional
    /// `schedule_timezone` use [`send_with_options`](Self::send_with_options).
    /// `POST /campaigns/:id/send`
    pub async fn send(&self, campaign_id: &str, scheduled_at: Option<&str>) -> Result<IdResponse> {
        let path = format!("/campaigns/{}/send", seg(campaign_id));
        let body = match scheduled_at {
            Some(at) => json!({ "scheduled_at": at }),
            None => json!({}),
        };
        self.config
            .send(self.config.request(Method::POST, &path).json(&body))
            .await
    }

    /// Send now, or schedule with [`SendCampaignOptions`] — `scheduled_at`
    /// plus an optional `schedule_timezone` (IANA name, persisted onto the
    /// campaign so daily batching evaluates batch-days in that zone), or a
    /// manual batch with `with_recipient_limit`. Use
    /// [`send_detailed`](Self::send_detailed) to read the whole answer.
    /// `POST /campaigns/:id/send`
    pub async fn send_with_options(
        &self,
        campaign_id: &str,
        options: SendCampaignOptions,
    ) -> Result<IdResponse> {
        let path = format!("/campaigns/{}/send", seg(campaign_id));
        self.config
            .send(self.config.request(Method::POST, &path).json(&options))
            .await
    }

    /// Like [`send_with_options`](Self::send_with_options), with an
    /// `Idempotency-Key` header (1–255 characters after trimming, as on
    /// `POST /emails`): a repeat with the same key and body gets the first
    /// answer back instead of a second send — or, for a manual batch, the
    /// NEXT batch.
    pub async fn send_with_idempotency_key(
        &self,
        campaign_id: &str,
        options: SendCampaignOptions,
        idempotency_key: &str,
    ) -> Result<IdResponse> {
        self.send_inner(campaign_id, options, Some(idempotency_key))
            .await
    }

    /// [`send_with_options`](Self::send_with_options) returning the whole
    /// answer — the campaign's status, its schedule, how many recipients were
    /// queued and, for a manual batch
    /// ([`SendCampaignOptions::with_recipient_limit`]), the batch that was
    /// created. `POST /campaigns/:id/send`
    pub async fn send_detailed(
        &self,
        campaign_id: &str,
        options: SendCampaignOptions,
    ) -> Result<CampaignSendResult> {
        self.send_inner(campaign_id, options, None).await
    }

    /// Like [`send_detailed`](Self::send_detailed), with an `Idempotency-Key`
    /// header: a repeat with the same key and body gets the first answer back
    /// instead of a second send.
    pub async fn send_detailed_with_idempotency_key(
        &self,
        campaign_id: &str,
        options: SendCampaignOptions,
        idempotency_key: &str,
    ) -> Result<CampaignSendResult> {
        self.send_inner(campaign_id, options, Some(idempotency_key))
            .await
    }

    async fn send_inner<T: serde::de::DeserializeOwned>(
        &self,
        campaign_id: &str,
        options: SendCampaignOptions,
        key: Option<&str>,
    ) -> Result<T> {
        let path = format!("/campaigns/{}/send", seg(campaign_id));
        let mut req = self.config.request(Method::POST, &path).json(&options);
        if let Some(key) = key {
            req = req.header("Idempotency-Key", key);
        }
        self.config.send(req).await
    }

    /// Stop a campaign's remaining work. `POST /campaigns/:id/cancel`
    ///
    /// Accepted only on `scheduled`, `recurring`, `paused` and `queued`; any
    /// other status is a `validation_error`. Which status you get back depends
    /// on how far the send got:
    /// - `scheduled` / `recurring` / `paused` → back to `draft`, editable and
    ///   re-sendable; the pending job is dropped, and for a recurring template
    ///   that also stops the recurrence.
    /// - `queued` (already fanning out) → `canceled`, which is TERMINAL. Part
    ///   of the audience has already been mailed, so it is deliberately not
    ///   re-sendable; copies already handed to the mail service cannot be
    ///   recalled. What stops is every remaining recipient — for a staggered
    ///   campaign, every future batch-day.
    ///
    /// Read the returned [`Campaign::status`] to see which happened.
    pub async fn cancel(&self, campaign_id: &str) -> Result<Campaign> {
        let path = format!("/campaigns/{}/cancel", seg(campaign_id));
        self.config
            .send(self.config.request(Method::POST, &path))
            .await
    }

    /// Per-campaign analytics (counts, engagement rates, top links).
    /// `GET /campaigns/:id/stats`
    pub async fn stats(&self, campaign_id: &str) -> Result<CampaignStats> {
        let path = format!("/campaigns/{}/stats", seg(campaign_id));
        self.config
            .send(self.config.request(Method::GET, &path))
            .await
    }

    /// Per-recipient engagement (who opened / clicked / replied). Each list is
    /// capped at 500 rows; this route is not paginated.
    /// `GET /campaigns/:id/engagement`
    pub async fn engagement(&self, campaign_id: &str) -> Result<CampaignEngagement> {
        let path = format!("/campaigns/{}/engagement", seg(campaign_id));
        self.config
            .send(self.config.request(Method::GET, &path))
            .await
    }

    /// A/B winner evaluation for an A/B campaign. Answers
    /// `422 validation_error` when the campaign is not an A/B test.
    /// `GET /campaigns/:id/ab`
    pub async fn ab(&self, campaign_id: &str) -> Result<CampaignAbResult> {
        let path = format!("/campaigns/{}/ab", seg(campaign_id));
        self.config
            .send(self.config.request(Method::GET, &path))
            .await
    }

    /// Delete a campaign. `DELETE /campaigns/:id`
    pub async fn remove(&self, campaign_id: &str) -> Result<RemovedResponse> {
        let path = format!("/campaigns/{}", seg(campaign_id));
        self.config
            .send(self.config.request(Method::DELETE, &path))
            .await
    }

    /// Copy a campaign (any status) into a new DRAFT, follow-up rules
    /// included. Returns `{ object: 'campaign', id, name }` of the copy.
    /// `POST /campaigns/:id/duplicate`
    pub async fn duplicate(&self, campaign_id: &str) -> Result<ObjectRef> {
        let path = format!("/campaigns/{}/duplicate", seg(campaign_id));
        self.config
            .send(self.config.request(Method::POST, &path))
            .await
    }

    /// Send a test of the campaign to 1–5 addresses (send scope). The subject
    /// is prefixed `[Test] `, merge tags render sample/fallback values, and
    /// the campaign's status is unchanged. `POST /campaigns/:id/test`
    pub async fn test(
        &self,
        campaign_id: &str,
        to: impl IntoIterator<Item = impl Into<String>>,
    ) -> Result<CampaignTestSend> {
        self.test_inner(campaign_id, to, None).await
    }

    /// Like [`test`](Self::test), with an `Idempotency-Key` header (1–255
    /// characters after trimming, as on `POST /emails`).
    pub async fn test_with_idempotency_key(
        &self,
        campaign_id: &str,
        to: impl IntoIterator<Item = impl Into<String>>,
        idempotency_key: &str,
    ) -> Result<CampaignTestSend> {
        self.test_inner(campaign_id, to, Some(idempotency_key))
            .await
    }

    async fn test_inner(
        &self,
        campaign_id: &str,
        to: impl IntoIterator<Item = impl Into<String>>,
        key: Option<&str>,
    ) -> Result<CampaignTestSend> {
        let path = format!("/campaigns/{}/test", seg(campaign_id));
        let to: Vec<String> = to.into_iter().map(Into::into).collect();
        let mut req = self
            .config
            .request(Method::POST, &path)
            .json(&json!({ "to": to }));
        if let Some(key) = key {
            req = req.header("Idempotency-Key", key);
        }
        self.config.send(req).await
    }

    /// Save the campaign's content as a new DRAFT template. Returns
    /// `{ object: 'template', id, name }`; `422 validation_error` when the
    /// campaign has no content. `POST /campaigns/:id/template`
    pub async fn save_as_template(&self, campaign_id: &str) -> Result<ObjectRef> {
        let path = format!("/campaigns/{}/template", seg(campaign_id));
        self.config
            .send(self.config.request(Method::POST, &path))
            .await
    }

    /// Resume a campaign that was `paused` by a reputation gate or a plan
    /// limit, after the server re-checks both (send scope). Fails with
    /// `409 validation_error` when it is not paused, changed meanwhile, or has
    /// no one left; with a quota / plan-limit error (e.g.
    /// `429 daily_quota_exceeded`) or a reputation-gate error when the cause
    /// still holds. `POST /campaigns/:id/continue`
    pub async fn continue_sending(&self, campaign_id: &str) -> Result<CampaignContinueResult> {
        self.continue_inner(campaign_id, None).await
    }

    /// Like [`continue_sending`](Self::continue_sending), with an
    /// `Idempotency-Key` header: a repeat with the same key gets the first
    /// answer back instead of resuming again.
    pub async fn continue_sending_with_idempotency_key(
        &self,
        campaign_id: &str,
        idempotency_key: &str,
    ) -> Result<CampaignContinueResult> {
        self.continue_inner(campaign_id, Some(idempotency_key))
            .await
    }

    async fn continue_inner(
        &self,
        campaign_id: &str,
        key: Option<&str>,
    ) -> Result<CampaignContinueResult> {
        let path = format!("/campaigns/{}/continue", seg(campaign_id));
        let mut req = self.config.request(Method::POST, &path);
        if let Some(key) = key {
            req = req.header("Idempotency-Key", key);
        }
        self.config.send(req).await
    }

    /// Bounced contacts still in the campaign's audience: a count, up to 25
    /// addresses, and a `version` to pass to
    /// [`remove_bounced_contacts`](Self::remove_bounced_contacts).
    /// `GET /campaigns/:id/bounced-contacts`
    pub async fn bounced_contacts(&self, campaign_id: &str) -> Result<CampaignBouncedContacts> {
        let path = format!("/campaigns/{}/bounced-contacts", seg(campaign_id));
        self.config
            .send(self.config.request(Method::GET, &path))
            .await
    }

    /// Delete the bounced contacts listed by
    /// [`bounced_contacts`](Self::bounced_contacts). `version` must be the one
    /// that call returned: `409 validation_error` if the list changed since
    /// (fetch again), `422` if it is not 64 hex characters.
    /// `POST /campaigns/:id/bounced-contacts`
    pub async fn remove_bounced_contacts(
        &self,
        campaign_id: &str,
        version: &str,
    ) -> Result<CampaignBouncedContactsRemoved> {
        let path = format!("/campaigns/{}/bounced-contacts", seg(campaign_id));
        self.config
            .send(
                self.config
                    .request(Method::POST, &path)
                    .json(&json!({ "version": version })),
            )
            .await
    }

    /// The campaign's send batches (newest first, at most 100) and whether
    /// another may be sent. Not paginated. `GET /campaigns/:id/batches`
    pub async fn batches(&self, campaign_id: &str) -> Result<CampaignBatches> {
        let path = format!("/campaigns/{}/batches", seg(campaign_id));
        self.config
            .send(self.config.request(Method::GET, &path))
            .await
    }

    /// Add a managed follow-up to a `sending` / `sent` campaign (write + send
    /// scope; at most 5 active, else `422`). `POST /campaigns/:id/followups`
    pub async fn create_followup(
        &self,
        campaign_id: &str,
        options: CampaignFollowupOptions,
    ) -> Result<CampaignFollowupWriteResult> {
        self.create_followup_inner(campaign_id, options, None).await
    }

    /// Like [`create_followup`](Self::create_followup), with an
    /// `Idempotency-Key` header: a repeat with the same key and body gets the
    /// first answer back instead of a second follow-up to the same people.
    pub async fn create_followup_with_idempotency_key(
        &self,
        campaign_id: &str,
        options: CampaignFollowupOptions,
        idempotency_key: &str,
    ) -> Result<CampaignFollowupWriteResult> {
        self.create_followup_inner(campaign_id, options, Some(idempotency_key))
            .await
    }

    async fn create_followup_inner(
        &self,
        campaign_id: &str,
        options: CampaignFollowupOptions,
        key: Option<&str>,
    ) -> Result<CampaignFollowupWriteResult> {
        let path = format!("/campaigns/{}/followups", seg(campaign_id));
        let mut req = self.config.request(Method::POST, &path).json(&options);
        if let Some(key) = key {
            req = req.header("Idempotency-Key", key);
        }
        self.config.send(req).await
    }

    /// Retrieve a managed follow-up with its delivery counts. Managed
    /// follow-ups only: one created inline with the campaign (`mode`
    /// `legacy` in [`Campaign::followups`](crate::Campaign::followups))
    /// answers `404 not_found` here, in `update_followup` and in
    /// `remove_followup`. `GET /campaigns/:id/followups/:followup_id`
    pub async fn get_followup(
        &self,
        campaign_id: &str,
        followup_id: &str,
    ) -> Result<CampaignFollowupDetail> {
        let path = format!(
            "/campaigns/{}/followups/{}",
            seg(campaign_id),
            seg(followup_id)
        );
        self.config
            .send(self.config.request(Method::GET, &path))
            .await
    }

    /// Replace a managed follow-up. Send the FULL follow-up again — it is
    /// validated exactly like [`create_followup`](Self::create_followup).
    /// `PATCH /campaigns/:id/followups/:followup_id`
    pub async fn update_followup(
        &self,
        campaign_id: &str,
        followup_id: &str,
        options: impl Into<UpdateCampaignFollowupOptions>,
    ) -> Result<CampaignFollowupWriteResult> {
        let path = format!(
            "/campaigns/{}/followups/{}",
            seg(campaign_id),
            seg(followup_id)
        );
        self.config
            .send(
                self.config
                    .request(Method::PATCH, &path)
                    .json(&options.into()),
            )
            .await
    }

    /// Cancel a managed follow-up (not a hard delete, so the answer is
    /// `{ object, id, canceled: true }`, not `deleted`).
    /// `DELETE /campaigns/:id/followups/:followup_id`
    pub async fn remove_followup(
        &self,
        campaign_id: &str,
        followup_id: &str,
    ) -> Result<CampaignFollowupCanceled> {
        let path = format!(
            "/campaigns/{}/followups/{}",
            seg(campaign_id),
            seg(followup_id)
        );
        self.config
            .send(self.config.request(Method::DELETE, &path))
            .await
    }
}

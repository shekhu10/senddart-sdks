//! `senddart.inboxes` — shared inboxes, with the nested `labels`, `threads`,
//! `drafts` and `agent` services. Thread and draft types live in
//! [`super::inbox_threads`] and [`super::inbox_drafts`].

use std::sync::Arc;

use reqwest::Method;
use serde::{Deserialize, Serialize};

use crate::client::{page_query, seg, Config};
use crate::services::inbox_drafts::InboxDraftsSvc;
use crate::services::inbox_threads::InboxThreadsSvc;
use crate::types::{ListResponse, PaginationParams, RemovedResponse, Result};

/// Collect any iterable of string-likes into owned strings.
pub(crate) fn strings(items: impl IntoIterator<Item = impl Into<String>>) -> Vec<String> {
    items.into_iter().map(Into::into).collect()
}

/// The colours a label can have (default `gray`).
pub const INBOX_LABEL_COLORS: &[&str] = &[
    "gray", "red", "orange", "amber", "green", "teal", "blue", "violet", "pink",
];

/// The actions an inbox agent may suggest.
pub const INBOX_AGENT_ACTIONS: &[&str] = &[
    "draft_reply",
    "apply_label",
    "assign",
    "archive",
    "mark_spam",
    "forward",
];

/// A shared inbox: one address on a domain the workspace sends from.
#[derive(Debug, Clone, Deserialize)]
pub struct Inbox {
    /// `inbox`.
    pub object: String,
    pub id: String,
    pub address: String,
    pub name: Option<String>,
    /// The "reply as" name.
    pub from_name: Option<String>,
    /// `list` | `grouped` | `board` | `swimlanes` | `cards`.
    pub view_mode: String,
    pub domain_id: String,
    pub domain: Option<String>,
    /// How mail arrives: `forward` | `ready` | `pending` | `off`.
    pub receiving: String,
    /// The platform address to forward to when `receiving` is `forward`.
    pub forward_address: Option<String>,
    /// Unread conversations in the Inbox folder.
    #[serde(default)]
    pub unread: u64,
    /// Unsent drafts.
    #[serde(default)]
    pub drafts: u64,
    pub last_received_at: Option<String>,
    pub created_at: Option<String>,
    /// Status of the inbox's domain (e.g. `verified`); `None` when unknown.
    #[serde(default)]
    pub domain_status: Option<String>,
}

/// Options for `inboxes.create` (`POST /inboxes`). Give `email_address` (its
/// domain must be one of yours), or `local` together with `domain_id`.
#[derive(Debug, Clone, Default, Serialize)]
pub struct CreateInboxOptions {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub email_address: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub local: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub domain_id: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub name: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub from_name: Option<String>,
    /// `domain` (turn receiving on for the domain) or `forward` (a platform
    /// address to forward to). Needed only when the domain sends but does not
    /// receive yet; otherwise that case is a 422 with code
    /// `receiving_choice_required` in the error body.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub receiving: Option<String>,
}

impl CreateInboxOptions {
    pub fn new() -> Self {
        Self::default()
    }

    /// The full address, e.g. `support@yourdomain.com`.
    pub fn with_email_address(mut self, email_address: impl Into<String>) -> Self {
        self.email_address = Some(email_address.into());
        self
    }

    /// The part before the `@`, used with [`with_domain_id`](Self::with_domain_id).
    pub fn with_local(mut self, local: impl Into<String>) -> Self {
        self.local = Some(local.into());
        self
    }

    pub fn with_domain_id(mut self, domain_id: impl Into<String>) -> Self {
        self.domain_id = Some(domain_id.into());
        self
    }

    pub fn with_name(mut self, name: impl Into<String>) -> Self {
        self.name = Some(name.into());
        self
    }

    pub fn with_from_name(mut self, from_name: impl Into<String>) -> Self {
        self.from_name = Some(from_name.into());
        self
    }

    pub fn with_receiving(mut self, receiving: impl Into<String>) -> Self {
        self.receiving = Some(receiving.into());
        self
    }
}

/// Params for `inboxes.list` (`GET /inboxes`); `None` returns every inbox.
#[derive(Debug, Clone, Default)]
pub struct ListInboxesParams {
    pub limit: Option<u32>,
    pub after: Option<String>,
    pub before: Option<String>,
}

impl ListInboxesParams {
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

    pub(crate) fn pagination(&self) -> PaginationParams {
        PaginationParams {
            limit: self.limit,
            after: self.after.clone(),
            before: self.before.clone(),
        }
    }
}

/// Options for `inboxes.update` (`PATCH /inboxes/:id`); only what is set is
/// changed.
#[derive(Debug, Clone, Default, Serialize)]
pub struct UpdateInboxOptions {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub name: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub from_name: Option<String>,
    /// `list` | `grouped` | `board` | `swimlanes` | `cards`.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub view_mode: Option<String>,
}

impl UpdateInboxOptions {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn with_name(mut self, name: impl Into<String>) -> Self {
        self.name = Some(name.into());
        self
    }

    pub fn with_from_name(mut self, from_name: impl Into<String>) -> Self {
        self.from_name = Some(from_name.into());
        self
    }

    pub fn with_view_mode(mut self, view_mode: impl Into<String>) -> Self {
        self.view_mode = Some(view_mode.into());
        self
    }
}

/// An inbox label: a name and a colour, unique per inbox ignoring case.
#[derive(Debug, Clone, Deserialize)]
pub struct InboxLabel {
    /// `inbox_label`.
    pub object: String,
    pub id: String,
    pub inbox_id: String,
    pub name: String,
    /// One of [`INBOX_LABEL_COLORS`].
    pub color: String,
    /// Conversations carrying the label.
    #[serde(default)]
    pub threads: u64,
}

/// Options for `inboxes.labels.create`.
#[derive(Debug, Clone, Serialize)]
pub struct CreateInboxLabelOptions {
    pub name: String,
    /// One of [`INBOX_LABEL_COLORS`]; the server defaults to `gray`.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub color: Option<String>,
}

impl CreateInboxLabelOptions {
    pub fn new(name: impl Into<String>) -> Self {
        Self {
            name: name.into(),
            color: None,
        }
    }

    pub fn with_color(mut self, color: impl Into<String>) -> Self {
        self.color = Some(color.into());
        self
    }
}

/// Options for `inboxes.labels.update`.
#[derive(Debug, Clone, Default, Serialize)]
pub struct UpdateInboxLabelOptions {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub name: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub color: Option<String>,
}

impl UpdateInboxLabelOptions {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn with_name(mut self, name: impl Into<String>) -> Self {
        self.name = Some(name.into());
        self
    }

    pub fn with_color(mut self, color: impl Into<String>) -> Self {
        self.color = Some(color.into());
        self
    }
}

/// `{ object, id, inbox_id, deleted }` — a removed label or draft.
#[derive(Debug, Clone, Deserialize)]
pub struct InboxRemovedResponse {
    pub object: String,
    pub id: String,
    pub inbox_id: String,
    pub deleted: bool,
}

/// The agent's tone: `length` 0 (concise) to 100 (expanded), `register` 0
/// (professional) to 100 (casual). Unset values are left as they are.
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct InboxAgentTone {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub length: Option<u32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub register: Option<u32>,
}

impl InboxAgentTone {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn with_length(mut self, length: u32) -> Self {
        self.length = Some(length);
        self
    }

    pub fn with_register(mut self, register: u32) -> Self {
        self.register = Some(register);
        self
    }
}

/// An inbox's AI agent settings — stored and shown only; nothing acts on
/// them by itself.
#[derive(Debug, Clone, Deserialize)]
pub struct InboxAgent {
    /// `inbox_agent`.
    pub object: String,
    pub inbox_id: String,
    #[serde(default)]
    pub instructions: String,
    #[serde(default)]
    pub actions: Vec<String>,
    pub tone: InboxAgentTone,
    #[serde(default)]
    pub available_actions: Vec<String>,
    /// `None` until the settings are first saved.
    pub updated_at: Option<String>,
}

/// Options for `inboxes.agent.update`; at least one field is required.
#[derive(Debug, Clone, Default, Serialize)]
pub struct UpdateInboxAgentOptions {
    /// At most 4,000 characters; `""` clears them.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub instructions: Option<String>,
    /// Replaces the allowed actions (see [`INBOX_AGENT_ACTIONS`]).
    #[serde(skip_serializing_if = "Option::is_none")]
    pub actions: Option<Vec<String>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub tone: Option<InboxAgentTone>,
}

impl UpdateInboxAgentOptions {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn with_instructions(mut self, instructions: impl Into<String>) -> Self {
        self.instructions = Some(instructions.into());
        self
    }

    pub fn with_actions(mut self, actions: impl IntoIterator<Item = impl Into<String>>) -> Self {
        self.actions = Some(strings(actions));
        self
    }

    pub fn with_tone(mut self, tone: InboxAgentTone) -> Self {
        self.tone = Some(tone);
        self
    }
}

pub(crate) fn inbox_path(inbox_id: &str) -> String {
    format!("/inboxes/{}", seg(inbox_id))
}

/// `senddart.inboxes`.
#[derive(Clone, Debug)]
pub struct InboxesSvc {
    pub(crate) config: Arc<Config>,
    /// `senddart.inboxes.labels`.
    pub labels: InboxLabelsSvc,
    /// `senddart.inboxes.threads` — conversations and answering them.
    pub threads: InboxThreadsSvc,
    /// `senddart.inboxes.drafts`.
    pub drafts: InboxDraftsSvc,
    /// `senddart.inboxes.agent` — AI agent settings.
    pub agent: InboxAgentSvc,
}

impl InboxesSvc {
    pub(crate) fn new(config: Arc<Config>) -> Self {
        Self {
            labels: InboxLabelsSvc {
                config: Arc::clone(&config),
            },
            threads: InboxThreadsSvc::new(Arc::clone(&config)),
            drafts: InboxDraftsSvc::new(Arc::clone(&config)),
            agent: InboxAgentSvc {
                config: Arc::clone(&config),
            },
            config,
        }
    }

    /// Create an inbox (201). `POST /inboxes`
    pub async fn create(&self, options: CreateInboxOptions) -> Result<Inbox> {
        let req = self.config.request(Method::POST, "/inboxes").json(&options);
        self.config.send(req).await
    }

    /// List the workspace's inboxes, newest first. `GET /inboxes`
    pub async fn list(&self, params: Option<ListInboxesParams>) -> Result<ListResponse<Inbox>> {
        let page = params.map(|p| p.pagination());
        let req = self
            .config
            .request(Method::GET, "/inboxes")
            .query(&page_query(page.as_ref()));
        self.config.send(req).await
    }

    /// Retrieve an inbox. `GET /inboxes/:id`
    pub async fn get(&self, inbox_id: &str) -> Result<Inbox> {
        let req = self.config.request(Method::GET, &inbox_path(inbox_id));
        self.config.send(req).await
    }

    /// Rename an inbox or change its "reply as" name or view mode.
    /// `PATCH /inboxes/:id`
    pub async fn update(&self, inbox_id: &str, options: UpdateInboxOptions) -> Result<Inbox> {
        let req = self
            .config
            .request(Method::PATCH, &inbox_path(inbox_id))
            .json(&options);
        self.config.send(req).await
    }

    /// Delete an inbox with its threads, labels and drafts; the messages stay
    /// under Emails. `DELETE /inboxes/:id`
    pub async fn remove(&self, inbox_id: &str) -> Result<RemovedResponse> {
        let req = self.config.request(Method::DELETE, &inbox_path(inbox_id));
        self.config.send(req).await
    }
}

/// `senddart.inboxes.labels`.
#[derive(Clone, Debug)]
pub struct InboxLabelsSvc {
    config: Arc<Config>,
}

impl InboxLabelsSvc {
    /// Create a label (201). `POST /inboxes/:id/labels`
    pub async fn create(
        &self,
        inbox_id: &str,
        options: CreateInboxLabelOptions,
    ) -> Result<InboxLabel> {
        let path = format!("{}/labels", inbox_path(inbox_id));
        let req = self.config.request(Method::POST, &path).json(&options);
        self.config.send(req).await
    }

    /// Every label of the inbox, with how many threads carry it.
    /// `GET /inboxes/:id/labels`
    pub async fn list(&self, inbox_id: &str) -> Result<ListResponse<InboxLabel>> {
        let path = format!("{}/labels", inbox_path(inbox_id));
        self.config
            .send(self.config.request(Method::GET, &path))
            .await
    }

    /// Rename or recolour a label. `PATCH /inboxes/:id/labels/:label_id`
    pub async fn update(
        &self,
        inbox_id: &str,
        label_id: &str,
        options: UpdateInboxLabelOptions,
    ) -> Result<InboxLabel> {
        let path = format!("{}/labels/{}", inbox_path(inbox_id), seg(label_id));
        let req = self.config.request(Method::PATCH, &path).json(&options);
        self.config.send(req).await
    }

    /// Delete a label; it comes off every thread, the threads stay.
    /// `DELETE /inboxes/:id/labels/:label_id`
    pub async fn remove(&self, inbox_id: &str, label_id: &str) -> Result<InboxRemovedResponse> {
        let path = format!("{}/labels/{}", inbox_path(inbox_id), seg(label_id));
        self.config
            .send(self.config.request(Method::DELETE, &path))
            .await
    }
}

/// `senddart.inboxes.agent`.
#[derive(Clone, Debug)]
pub struct InboxAgentSvc {
    config: Arc<Config>,
}

impl InboxAgentSvc {
    /// The inbox's AI agent settings (defaults until first saved).
    /// `GET /inboxes/:id/agent`
    pub async fn get(&self, inbox_id: &str) -> Result<InboxAgent> {
        let path = format!("{}/agent", inbox_path(inbox_id));
        self.config
            .send(self.config.request(Method::GET, &path))
            .await
    }

    /// Change some of the agent settings. `PATCH /inboxes/:id/agent`
    pub async fn update(
        &self,
        inbox_id: &str,
        options: UpdateInboxAgentOptions,
    ) -> Result<InboxAgent> {
        let path = format!("{}/agent", inbox_path(inbox_id));
        let req = self.config.request(Method::PATCH, &path).json(&options);
        self.config.send(req).await
    }
}

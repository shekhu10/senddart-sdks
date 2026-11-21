//! `senddart.inboxes.drafts` — an inbox's unsent messages.

use std::sync::Arc;

use reqwest::Method;
use serde::{Deserialize, Serialize};

use crate::client::{page_query, seg, Config};
use crate::services::email_types::Attachment;
use crate::services::inbox_thread_types::InboxSendResult;
use crate::services::inboxes::{inbox_path, strings, InboxRemovedResponse};
use crate::types::{ListResponse, PaginationParams, Result};

/// A file saved on a draft.
#[derive(Debug, Clone, Deserialize)]
pub struct InboxDraftAttachment {
    pub id: String,
    pub filename: Option<String>,
    pub content_type: Option<String>,
    #[serde(default)]
    pub size: u64,
}

/// An unsent message of an inbox.
#[derive(Debug, Clone, Deserialize)]
pub struct InboxDraft {
    /// `inbox_draft`.
    pub object: String,
    pub id: String,
    pub inbox_id: String,
    /// `compose` | `reply` | `reply_all` | `forward`.
    pub mode: String,
    /// `None` for a new message (`compose`).
    pub thread_id: Option<String>,
    pub reply_to_id: Option<String>,
    #[serde(default)]
    pub to: Vec<String>,
    #[serde(default)]
    pub cc: Vec<String>,
    #[serde(default)]
    pub bcc: Vec<String>,
    #[serde(default)]
    pub subject: String,
    #[serde(default)]
    pub html: String,
    #[serde(default)]
    pub text: String,
    #[serde(default)]
    pub attachments: Vec<InboxDraftAttachment>,
    /// Who wrote it.
    pub author: Option<String>,
    pub updated_at: Option<String>,
}

/// Options for `inboxes.drafts.create`. Every mode but `compose` answers
/// `email_id`, a message of one of the inbox's threads; a message has at most
/// one open answer, and asking again returns that draft.
#[derive(Debug, Clone, Default, Serialize)]
pub struct CreateInboxDraftOptions {
    /// `compose` (default) | `reply` | `reply_all` | `forward`.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub mode: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub email_id: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub to: Option<Vec<String>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub cc: Option<Vec<String>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub bcc: Option<Vec<String>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub subject: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub html: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub text: Option<String>,
    /// At most 20 files, each with base64 `content` (a `path` is refused).
    #[serde(skip_serializing_if = "Option::is_none")]
    pub attachments: Option<Vec<Attachment>>,
}

/// Options for `inboxes.drafts.update`; only what is set is changed.
/// Recipients are checked when the draft is sent.
#[derive(Debug, Clone, Default, Serialize)]
pub struct UpdateInboxDraftOptions {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub to: Option<Vec<String>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub cc: Option<Vec<String>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub bcc: Option<Vec<String>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub subject: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub html: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub text: Option<String>,
}

macro_rules! draft_setters {
    ($name:ident) => {
        impl $name {
            pub fn new() -> Self {
                Self::default()
            }

            pub fn with_to(mut self, to: impl IntoIterator<Item = impl Into<String>>) -> Self {
                self.to = Some(strings(to));
                self
            }

            pub fn with_cc(mut self, cc: impl IntoIterator<Item = impl Into<String>>) -> Self {
                self.cc = Some(strings(cc));
                self
            }

            pub fn with_bcc(mut self, bcc: impl IntoIterator<Item = impl Into<String>>) -> Self {
                self.bcc = Some(strings(bcc));
                self
            }

            pub fn with_subject(mut self, subject: impl Into<String>) -> Self {
                self.subject = Some(subject.into());
                self
            }

            pub fn with_html(mut self, html: impl Into<String>) -> Self {
                self.html = Some(html.into());
                self
            }

            pub fn with_text(mut self, text: impl Into<String>) -> Self {
                self.text = Some(text.into());
                self
            }
        }
    };
}

draft_setters!(CreateInboxDraftOptions);
draft_setters!(UpdateInboxDraftOptions);

impl CreateInboxDraftOptions {
    pub fn with_mode(mut self, mode: impl Into<String>) -> Self {
        self.mode = Some(mode.into());
        self
    }

    /// The thread email being answered (every mode but `compose`).
    pub fn with_email_id(mut self, email_id: impl Into<String>) -> Self {
        self.email_id = Some(email_id.into());
        self
    }

    pub fn with_attachments(mut self, attachments: Vec<Attachment>) -> Self {
        self.attachments = Some(attachments);
        self
    }
}

/// Params for `inboxes.drafts.list`; `None` returns every draft.
#[derive(Debug, Clone, Default)]
pub struct ListInboxDraftsParams {
    pub limit: Option<u32>,
    pub after: Option<String>,
    pub before: Option<String>,
}

impl ListInboxDraftsParams {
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
}

/// `senddart.inboxes.drafts`.
#[derive(Clone, Debug)]
pub struct InboxDraftsSvc {
    config: Arc<Config>,
}

fn draft_path(inbox_id: &str, draft_id: &str) -> String {
    format!("{}/drafts/{}", inbox_path(inbox_id), seg(draft_id))
}

impl InboxDraftsSvc {
    pub(crate) fn new(config: Arc<Config>) -> Self {
        Self { config }
    }

    /// Open a draft (201). `POST /inboxes/:id/drafts`
    pub async fn create(
        &self,
        inbox_id: &str,
        options: CreateInboxDraftOptions,
    ) -> Result<InboxDraft> {
        let path = format!("{}/drafts", inbox_path(inbox_id));
        let req = self.config.request(Method::POST, &path).json(&options);
        self.config.send(req).await
    }

    /// The inbox's drafts, most recently edited first.
    /// `GET /inboxes/:id/drafts`
    pub async fn list(
        &self,
        inbox_id: &str,
        params: Option<ListInboxDraftsParams>,
    ) -> Result<ListResponse<InboxDraft>> {
        let page = params.map(|p| PaginationParams {
            limit: p.limit,
            after: p.after,
            before: p.before,
        });
        let path = format!("{}/drafts", inbox_path(inbox_id));
        let req = self
            .config
            .request(Method::GET, &path)
            .query(&page_query(page.as_ref()));
        self.config.send(req).await
    }

    /// Retrieve a draft. `GET /inboxes/:id/drafts/:draft_id`
    pub async fn get(&self, inbox_id: &str, draft_id: &str) -> Result<InboxDraft> {
        let req = self
            .config
            .request(Method::GET, &draft_path(inbox_id, draft_id));
        self.config.send(req).await
    }

    /// Edit a draft. `PATCH /inboxes/:id/drafts/:draft_id`
    pub async fn update(
        &self,
        inbox_id: &str,
        draft_id: &str,
        options: UpdateInboxDraftOptions,
    ) -> Result<InboxDraft> {
        let req = self
            .config
            .request(Method::PATCH, &draft_path(inbox_id, draft_id))
            .json(&options);
        self.config.send(req).await
    }

    /// Discard a draft. `DELETE /inboxes/:id/drafts/:draft_id`
    pub async fn remove(&self, inbox_id: &str, draft_id: &str) -> Result<InboxRemovedResponse> {
        let req = self
            .config
            .request(Method::DELETE, &draft_path(inbox_id, draft_id));
        self.config.send(req).await
    }

    /// Send the draft from the inbox address, file it in its conversation and
    /// remove it (needs a full-access key).
    /// `POST /inboxes/:id/drafts/:draft_id/send`
    pub async fn send(&self, inbox_id: &str, draft_id: &str) -> Result<InboxSendResult> {
        self.send_inner(inbox_id, draft_id, None).await
    }

    /// Like [`send`](Self::send), with an `Idempotency-Key` so a retried
    /// request never sends the message twice.
    pub async fn send_with_idempotency_key(
        &self,
        inbox_id: &str,
        draft_id: &str,
        key: &str,
    ) -> Result<InboxSendResult> {
        self.send_inner(inbox_id, draft_id, Some(key)).await
    }

    async fn send_inner(
        &self,
        inbox_id: &str,
        draft_id: &str,
        key: Option<&str>,
    ) -> Result<InboxSendResult> {
        let path = format!("{}/send", draft_path(inbox_id, draft_id));
        let mut req = self.config.request(Method::POST, &path);
        if let Some(key) = key {
            req = req.header("Idempotency-Key", key);
        }
        self.config.send(req).await
    }
}

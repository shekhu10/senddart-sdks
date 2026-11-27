//! `senddart.inboxes.threads` — an inbox's conversations: list, search, read,
//! file, label, and answer (reply / forward). Types live in
//! [`super::inbox_thread_types`].

use std::sync::Arc;

use reqwest::Method;
use serde::Serialize;

use crate::client::{seg, Config};
use crate::services::inbox_thread_types::{
    AddInboxThreadLabelsOptions, ForwardInboxThreadEmailOptions, InboxEmail, InboxSendResult,
    InboxThread, InboxThreadRemovedResponse, ListInboxThreadEmailsParams, ListInboxThreadsParams,
    ReplyInboxThreadEmailOptions, SearchInboxThreadsParams, SetInboxThreadLabelsOptions,
    UpdateInboxThreadOptions,
};
use crate::services::inboxes::inbox_path;
use crate::types::{ListResponse, Result};

/// `senddart.inboxes.threads`.
#[derive(Clone, Debug)]
pub struct InboxThreadsSvc {
    config: Arc<Config>,
}

fn thread_path(inbox_id: &str, thread_id: &str) -> String {
    format!("{}/threads/{}", inbox_path(inbox_id), seg(thread_id))
}

impl InboxThreadsSvc {
    pub(crate) fn new(config: Arc<Config>) -> Self {
        Self { config }
    }

    /// One page of conversations, most recently active first.
    /// `GET /inboxes/:id/threads`
    pub async fn list(
        &self,
        inbox_id: &str,
        params: Option<ListInboxThreadsParams>,
    ) -> Result<ListResponse<InboxThread>> {
        let query = params.map(|p| p.to_query()).unwrap_or_default();
        let path = format!("{}/threads", inbox_path(inbox_id));
        let req = self.config.request(Method::GET, &path).query(&query);
        self.config.send(req).await
    }

    /// Search conversations. `GET /inboxes/:id/threads/search`
    pub async fn search(
        &self,
        inbox_id: &str,
        params: SearchInboxThreadsParams,
    ) -> Result<ListResponse<InboxThread>> {
        let path = format!("{}/threads/search", inbox_path(inbox_id));
        let req = self
            .config
            .request(Method::GET, &path)
            .query(&params.to_query());
        self.config.send(req).await
    }

    /// One conversation (its messages: [`list_emails`](Self::list_emails)).
    /// `GET /inboxes/:id/threads/:thread_id`
    pub async fn get(&self, inbox_id: &str, thread_id: &str) -> Result<InboxThread> {
        let req = self
            .config
            .request(Method::GET, &thread_path(inbox_id, thread_id));
        self.config.send(req).await
    }

    /// File a conversation, mark it read or unread, or (un)assign it.
    /// `PATCH /inboxes/:id/threads/:thread_id`
    pub async fn update(
        &self,
        inbox_id: &str,
        thread_id: &str,
        options: UpdateInboxThreadOptions,
    ) -> Result<InboxThread> {
        let req = self
            .config
            .request(Method::PATCH, &thread_path(inbox_id, thread_id))
            .json(&options);
        self.config.send(req).await
    }

    /// Move a conversation to Trash; one already in Trash is removed for good.
    /// `DELETE /inboxes/:id/threads/:thread_id`
    pub async fn remove(
        &self,
        inbox_id: &str,
        thread_id: &str,
    ) -> Result<InboxThreadRemovedResponse> {
        let req = self
            .config
            .request(Method::DELETE, &thread_path(inbox_id, thread_id));
        self.config.send(req).await
    }

    /// Add labels. `POST /inboxes/:id/threads/:thread_id/labels`
    pub async fn add_labels(
        &self,
        inbox_id: &str,
        thread_id: &str,
        options: AddInboxThreadLabelsOptions,
    ) -> Result<InboxThread> {
        let path = format!("{}/labels", thread_path(inbox_id, thread_id));
        let req = self.config.request(Method::POST, &path).json(&options);
        self.config.send(req).await
    }

    /// Replace the labels. `PUT /inboxes/:id/threads/:thread_id/labels`
    pub async fn set_labels(
        &self,
        inbox_id: &str,
        thread_id: &str,
        options: SetInboxThreadLabelsOptions,
    ) -> Result<InboxThread> {
        let path = format!("{}/labels", thread_path(inbox_id, thread_id));
        let req = self.config.request(Method::PUT, &path).json(&options);
        self.config.send(req).await
    }

    /// Take one label off. `DELETE /inboxes/:id/threads/:thread_id/labels/:label_id`
    pub async fn remove_label(
        &self,
        inbox_id: &str,
        thread_id: &str,
        label_id: &str,
    ) -> Result<InboxThread> {
        let path = format!(
            "{}/labels/{}",
            thread_path(inbox_id, thread_id),
            seg(label_id)
        );
        self.config
            .send(self.config.request(Method::DELETE, &path))
            .await
    }

    /// The first page (up to 100) of the conversation's messages, oldest
    /// first; `has_more` says more follow
    /// ([`list_emails_with_params`](Self::list_emails_with_params) pages on).
    /// `GET /inboxes/:id/threads/:thread_id/emails`
    pub async fn list_emails(
        &self,
        inbox_id: &str,
        thread_id: &str,
    ) -> Result<ListResponse<InboxEmail>> {
        self.list_emails_with_params(inbox_id, thread_id, None)
            .await
    }

    /// One page of the conversation's messages, oldest first. While
    /// `has_more` is true, call again with `after` set to the last message's
    /// `id`. `GET /inboxes/:id/threads/:thread_id/emails`
    pub async fn list_emails_with_params(
        &self,
        inbox_id: &str,
        thread_id: &str,
        params: Option<ListInboxThreadEmailsParams>,
    ) -> Result<ListResponse<InboxEmail>> {
        let query = params.map(|p| p.to_query()).unwrap_or_default();
        let path = format!("{}/emails", thread_path(inbox_id, thread_id));
        let req = self.config.request(Method::GET, &path).query(&query);
        self.config.send(req).await
    }

    /// One message of the conversation.
    /// `GET /inboxes/:id/threads/:thread_id/emails/:email_id`
    pub async fn get_email(
        &self,
        inbox_id: &str,
        thread_id: &str,
        email_id: &str,
    ) -> Result<InboxEmail> {
        let path = format!(
            "{}/emails/{}",
            thread_path(inbox_id, thread_id),
            seg(email_id)
        );
        self.config
            .send(self.config.request(Method::GET, &path))
            .await
    }

    /// Reply from the inbox address (needs a full-access key).
    /// `POST /inboxes/:id/threads/:thread_id/emails/:email_id/reply`
    pub async fn reply(
        &self,
        inbox_id: &str,
        thread_id: &str,
        email_id: &str,
        options: ReplyInboxThreadEmailOptions,
    ) -> Result<InboxSendResult> {
        self.answer(inbox_id, thread_id, email_id, "reply", &options, None)
            .await
    }

    /// Like [`reply`](Self::reply), with an `Idempotency-Key`: a retry with the
    /// same key and body returns the first answer and sends nothing.
    pub async fn reply_with_idempotency_key(
        &self,
        inbox_id: &str,
        thread_id: &str,
        email_id: &str,
        options: ReplyInboxThreadEmailOptions,
        key: &str,
    ) -> Result<InboxSendResult> {
        self.answer(inbox_id, thread_id, email_id, "reply", &options, Some(key))
            .await
    }

    /// Forward from the inbox address (needs a full-access key).
    /// `POST /inboxes/:id/threads/:thread_id/emails/:email_id/forward`
    pub async fn forward(
        &self,
        inbox_id: &str,
        thread_id: &str,
        email_id: &str,
        options: ForwardInboxThreadEmailOptions,
    ) -> Result<InboxSendResult> {
        self.answer(inbox_id, thread_id, email_id, "forward", &options, None)
            .await
    }

    /// Like [`forward`](Self::forward), with an `Idempotency-Key`.
    pub async fn forward_with_idempotency_key(
        &self,
        inbox_id: &str,
        thread_id: &str,
        email_id: &str,
        options: ForwardInboxThreadEmailOptions,
        key: &str,
    ) -> Result<InboxSendResult> {
        self.answer(
            inbox_id,
            thread_id,
            email_id,
            "forward",
            &options,
            Some(key),
        )
        .await
    }

    async fn answer(
        &self,
        inbox_id: &str,
        thread_id: &str,
        email_id: &str,
        kind: &str,
        body: &impl Serialize,
        key: Option<&str>,
    ) -> Result<InboxSendResult> {
        let path = format!(
            "{}/emails/{}/{kind}",
            thread_path(inbox_id, thread_id),
            seg(email_id)
        );
        let mut req = self.config.request(Method::POST, &path).json(body);
        if let Some(key) = key {
            req = req.header("Idempotency-Key", key);
        }
        self.config.send(req).await
    }
}

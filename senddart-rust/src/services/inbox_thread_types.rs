//! Request and response types for `senddart.inboxes.threads`.

use serde::{Deserialize, Serialize};
use serde_json::Value;

use crate::services::email_types::Attachment;
use crate::services::inboxes::strings;

/// One person in a conversation (`{ a, n }` on the wire).
#[derive(Debug, Clone, Deserialize)]
pub struct InboxParticipant {
    #[serde(rename = "a")]
    pub address: String,
    #[serde(rename = "n", default)]
    pub name: Option<String>,
}

/// A label as carried on a thread.
#[derive(Debug, Clone, Deserialize)]
pub struct InboxThreadLabel {
    pub id: String,
    pub name: String,
    pub color: String,
}

/// One conversation of an inbox.
#[derive(Debug, Clone, Deserialize)]
pub struct InboxThread {
    /// `inbox_thread`.
    pub object: String,
    pub id: String,
    pub inbox_id: String,
    pub subject: Option<String>,
    #[serde(default)]
    pub snippet: String,
    #[serde(default)]
    pub participants: Vec<InboxParticipant>,
    /// `inbox` | `archive` | `spam` | `trash`.
    pub folder: String,
    #[serde(default)]
    pub unread: bool,
    /// A teammate's address; `None` when unassigned.
    pub assignee: Option<String>,
    /// Number of messages.
    #[serde(default)]
    pub messages: u64,
    /// Every message is one the inbox sent.
    #[serde(default)]
    pub sent_only: bool,
    #[serde(default)]
    pub has_attachments: bool,
    #[serde(default)]
    pub has_draft: bool,
    #[serde(default)]
    pub labels: Vec<InboxThreadLabel>,
    /// Board column id.
    pub column: Option<String>,
    pub last_message_at: Option<String>,
    /// When the thread went to Trash (kept 30 days).
    pub trashed_at: Option<String>,
}

/// Answer of `threads.remove`: a thread not in Trash moves there
/// (`deleted: false`); one already in Trash is removed for good.
#[derive(Debug, Clone, Deserialize)]
pub struct InboxThreadRemovedResponse {
    pub object: String,
    pub id: String,
    pub inbox_id: String,
    pub deleted: bool,
    /// `trash`.
    pub folder: String,
}

/// A file of an inbox email.
#[derive(Debug, Clone, Deserialize)]
pub struct InboxEmailAttachment {
    pub id: String,
    pub filename: Option<String>,
    pub content_type: Option<String>,
    #[serde(default)]
    pub size: u64,
    /// Download path of a received file; `None` for sent mail.
    pub url: Option<String>,
}

/// One message of a conversation.
#[derive(Debug, Clone, Deserialize)]
pub struct InboxEmail {
    /// `inbox_email`.
    pub object: String,
    pub id: String,
    pub inbox_id: String,
    pub thread_id: String,
    /// `in` (received) | `out` (sent).
    pub direction: String,
    /// The received-email or sent-email id, where Emails shows it.
    pub source_id: String,
    /// `false` when deleted from Emails or aged out of retention.
    #[serde(default)]
    pub stored: bool,
    pub from: Option<String>,
    pub from_name: Option<String>,
    pub reply_to: Option<String>,
    #[serde(default)]
    pub to: Vec<String>,
    #[serde(default)]
    pub cc: Vec<String>,
    #[serde(default)]
    pub bcc: Vec<String>,
    pub subject: Option<String>,
    pub html: Option<String>,
    pub text: Option<String>,
    pub message_id: Option<String>,
    /// A received message that failed the spam check.
    #[serde(default)]
    pub flagged: bool,
    /// Delivery state of a sent message; `None` for received mail.
    pub status: Option<String>,
    pub error: Option<String>,
    #[serde(default)]
    pub attachments: Vec<InboxEmailAttachment>,
    pub created_at: Option<String>,
}

/// `{ object: "email", id, inbox_id, thread_id, suppressed }` — a reply,
/// forward or draft that was sent.
#[derive(Debug, Clone, Deserialize)]
pub struct InboxSendResult {
    pub object: String,
    pub id: String,
    pub inbox_id: String,
    pub thread_id: Option<String>,
    /// Recipients left out because they are on the suppression list; empty
    /// when none were.
    #[serde(default)]
    pub suppressed: Vec<String>,
    /// The original files a forward could not attach; empty when every file
    /// went.
    #[serde(default)]
    pub skipped_attachments: Vec<String>,
}

macro_rules! thread_query {
    ($(#[$doc:meta])* $name:ident) => {
        $(#[$doc])*
        #[derive(Debug, Clone, Default)]
        pub struct $name {
            pub limit: Option<u32>,
            /// The last thread id of the previous page (threads page forward only).
            pub after: Option<String>,
            /// `inbox` (default) | `sent` | `archive` | `spam` | `trash`.
            pub folder: Option<String>,
            /// A label id.
            pub label: Option<String>,
            /// The dashboard's search syntax: `from:` `to:` `label:`
            /// `has:attachment` `is:unread` `after:` `before:`.
            pub query: Option<String>,
            /// Comma-separated addresses.
            pub from: Option<String>,
            /// Comma-separated addresses.
            pub to: Option<String>,
            /// `YYYY-MM-DD`.
            pub start_date: Option<String>,
            /// `YYYY-MM-DD`, exclusive.
            pub end_date: Option<String>,
            pub unread: Option<bool>,
        }

        impl $name {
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

            pub fn with_folder(mut self, folder: impl Into<String>) -> Self {
                self.folder = Some(folder.into());
                self
            }

            pub fn with_label(mut self, label: impl Into<String>) -> Self {
                self.label = Some(label.into());
                self
            }

            pub fn with_query(mut self, query: impl Into<String>) -> Self {
                self.query = Some(query.into());
                self
            }

            pub fn with_from(mut self, from: impl Into<String>) -> Self {
                self.from = Some(from.into());
                self
            }

            pub fn with_to(mut self, to: impl Into<String>) -> Self {
                self.to = Some(to.into());
                self
            }

            pub fn with_start_date(mut self, start_date: impl Into<String>) -> Self {
                self.start_date = Some(start_date.into());
                self
            }

            pub fn with_end_date(mut self, end_date: impl Into<String>) -> Self {
                self.end_date = Some(end_date.into());
                self
            }

            pub fn with_unread(mut self, unread: bool) -> Self {
                self.unread = Some(unread);
                self
            }

            pub(crate) fn to_query(&self) -> Vec<(&'static str, String)> {
                let mut q = Vec::new();
                if let Some(limit) = self.limit {
                    q.push(("limit", limit.to_string()));
                }
                for (key, value) in [
                    ("after", &self.after),
                    ("folder", &self.folder),
                    ("label", &self.label),
                    ("query", &self.query),
                    ("from", &self.from),
                    ("to", &self.to),
                    ("start_date", &self.start_date),
                    ("end_date", &self.end_date),
                ] {
                    if let Some(v) = value {
                        q.push((key, v.clone()));
                    }
                }
                if let Some(unread) = self.unread {
                    q.push(("unread", unread.to_string()));
                }
                q
            }
        }
    };
}

thread_query!(
    /// Params for `inboxes.threads.list` (`GET /inboxes/:id/threads`).
    ListInboxThreadsParams
);
thread_query!(
    /// Params for `inboxes.threads.search` (`GET /inboxes/:id/threads/search`).
    /// A search looks across Inbox, Sent and Archive unless `folder` is
    /// `spam` or `trash`.
    SearchInboxThreadsParams
);

/// Params for `inboxes.threads.list_emails_with_params`
/// (`GET /inboxes/:id/threads/:thread_id/emails`). Messages come oldest
/// first and page forward only: `after` is the `id` of the last message of
/// the previous page; keep calling while `has_more` is true.
#[derive(Debug, Clone, Default)]
pub struct ListInboxThreadEmailsParams {
    /// 1–100 (default 100).
    pub limit: Option<u32>,
    /// The `id` of the last message of the previous page.
    pub after: Option<String>,
}

impl ListInboxThreadEmailsParams {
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

    pub(crate) fn to_query(&self) -> Vec<(&'static str, String)> {
        let mut q = Vec::new();
        if let Some(limit) = self.limit {
            q.push(("limit", limit.to_string()));
        }
        if let Some(after) = &self.after {
            q.push(("after", after.clone()));
        }
        q
    }
}

/// Options for `inboxes.threads.update`. Labels have their own calls.
#[derive(Debug, Clone, Default, Serialize)]
pub struct UpdateInboxThreadOptions {
    /// `inbox` | `archive` | `spam` | `trash`.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub folder: Option<String>,
    /// Mark read (`true`) or unread (`false`).
    #[serde(skip_serializing_if = "Option::is_none")]
    pub read: Option<bool>,
    /// `Some(Value::String(addr))` assigns, `Some(Value::Null)` unassigns.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub assignee: Option<Value>,
}

impl UpdateInboxThreadOptions {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn with_folder(mut self, folder: impl Into<String>) -> Self {
        self.folder = Some(folder.into());
        self
    }

    pub fn with_read(mut self, read: bool) -> Self {
        self.read = Some(read);
        self
    }

    /// Assign the thread to a teammate (their address).
    pub fn with_assignee(mut self, assignee: impl Into<String>) -> Self {
        self.assignee = Some(Value::String(assignee.into()));
        self
    }

    /// Unassign the thread (sends `assignee: null`).
    pub fn clear_assignee(mut self) -> Self {
        self.assignee = Some(Value::Null);
        self
    }
}

/// Options for `inboxes.threads.add_labels` — label ids to add.
#[derive(Debug, Clone, Serialize)]
pub struct AddInboxThreadLabelsOptions {
    pub labels: Vec<String>,
}

impl AddInboxThreadLabelsOptions {
    pub fn new(labels: impl IntoIterator<Item = impl Into<String>>) -> Self {
        Self {
            labels: strings(labels),
        }
    }
}

/// Options for `inboxes.threads.set_labels` — the thread's only labels (an
/// empty list clears them).
#[derive(Debug, Clone, Serialize)]
pub struct SetInboxThreadLabelsOptions {
    pub labels: Vec<String>,
}

impl SetInboxThreadLabelsOptions {
    pub fn new(labels: impl IntoIterator<Item = impl Into<String>>) -> Self {
        Self {
            labels: strings(labels),
        }
    }
}

/// Options for `inboxes.threads.reply`. Goes to the sender (everyone with
/// `reply_all`) unless `to` is set; `html`, `text` or an attachment is
/// required.
#[derive(Debug, Clone, Default, Serialize)]
pub struct ReplyInboxThreadEmailOptions {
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
    #[serde(skip_serializing_if = "Option::is_none")]
    pub reply_all: Option<bool>,
    /// At most 20, as on `emails.send` (content or path).
    #[serde(skip_serializing_if = "Option::is_none")]
    pub attachments: Option<Vec<Attachment>>,
}

/// Options for `inboxes.threads.forward`; `to` is required.
#[derive(Debug, Clone, Serialize)]
pub struct ForwardInboxThreadEmailOptions {
    pub to: Vec<String>,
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
    #[serde(skip_serializing_if = "Option::is_none")]
    pub attachments: Option<Vec<Attachment>>,
}

macro_rules! answer_setters {
    ($name:ident) => {
        impl $name {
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

            pub fn with_attachments(mut self, attachments: Vec<Attachment>) -> Self {
                self.attachments = Some(attachments);
                self
            }
        }
    };
}

answer_setters!(ReplyInboxThreadEmailOptions);
answer_setters!(ForwardInboxThreadEmailOptions);

impl ReplyInboxThreadEmailOptions {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn with_to(mut self, to: impl IntoIterator<Item = impl Into<String>>) -> Self {
        self.to = Some(strings(to));
        self
    }

    pub fn with_reply_all(mut self, reply_all: bool) -> Self {
        self.reply_all = Some(reply_all);
        self
    }
}

impl ForwardInboxThreadEmailOptions {
    pub fn new(to: impl IntoIterator<Item = impl Into<String>>) -> Self {
        Self {
            to: strings(to),
            cc: None,
            bcc: None,
            subject: None,
            html: None,
            text: None,
            attachments: None,
        }
    }
}

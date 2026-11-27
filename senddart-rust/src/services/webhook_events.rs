//! `webhooks.list_events` / `get_event` / `list_event_attempts` /
//! `replay_event` — what an endpoint was sent, and sending it again.

use reqwest::Method;
use serde::Deserialize;
use serde_json::Value;

use crate::client::seg;
use crate::services::webhooks::WebhooksSvc;
use crate::types::{ListResponse, Result};

/// One event an endpoint was sent, across all its attempts.
#[derive(Debug, Clone, Deserialize)]
pub struct WebhookEvent {
    /// `webhook_event`.
    pub object: String,
    /// The message id, `msg_…`.
    pub id: String,
    pub webhook_id: String,
    /// The event name, e.g. `email.delivered`.
    #[serde(rename = "type")]
    pub event_type: String,
    /// `delivered` | `failed` | `retrying`.
    pub status: String,
    #[serde(default)]
    pub attempts: u64,
    /// The last attempt's HTTP status, when one came back.
    pub response_status: Option<u16>,
    pub error: Option<String>,
    pub created_at: String,
    pub last_attempt_at: String,
    /// The exact JSON body that was posted to the endpoint — the envelope
    /// `{ type, created_at, data }`, with the event's fields under `data`.
    /// `webhooks.get_event` only.
    #[serde(default)]
    pub payload: Option<Value>,
}

/// One try at delivering an event.
#[derive(Debug, Clone, Deserialize)]
pub struct WebhookEventAttempt {
    /// `webhook_event_attempt`.
    pub object: String,
    pub id: String,
    pub event_id: String,
    pub attempt: u64,
    /// `succeeded` | `failed`.
    pub status: String,
    pub response_status: Option<u16>,
    pub error: Option<String>,
    pub created_at: String,
}

/// Answer of `webhooks.replay_event` when the endpoint took the replay: the
/// new attempt and the event after it. A replay it did not take is an
/// `Err` instead (see `replay_event`).
#[derive(Debug, Clone, Deserialize)]
pub struct WebhookEventReplay {
    /// `webhook_event_replay`.
    pub object: String,
    pub id: String,
    /// `Some(true)` on a returned replay.
    #[serde(default)]
    pub delivered: Option<bool>,
    pub attempt: WebhookEventAttempt,
    pub event: WebhookEvent,
}

/// Params for `webhooks.list_events` (newest first).
#[derive(Debug, Clone, Default)]
pub struct ListWebhookEventsParams {
    /// 1–100 (default 20).
    pub limit: Option<u32>,
    /// The last event id of the previous page.
    pub after: Option<String>,
    /// `delivered` | `failed` | `retrying`.
    pub status: Option<String>,
    /// An event name such as `email.bounced`.
    pub event_type: Option<String>,
}

impl ListWebhookEventsParams {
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

    pub fn with_status(mut self, status: impl Into<String>) -> Self {
        self.status = Some(status.into());
        self
    }

    /// Only events of this type (sent as `type`).
    pub fn with_type(mut self, event_type: impl Into<String>) -> Self {
        self.event_type = Some(event_type.into());
        self
    }

    pub(crate) fn to_query(&self) -> Vec<(&'static str, String)> {
        let mut q = Vec::new();
        if let Some(limit) = self.limit {
            q.push(("limit", limit.to_string()));
        }
        for (key, value) in [
            ("after", &self.after),
            ("status", &self.status),
            ("type", &self.event_type),
        ] {
            if let Some(v) = value {
                q.push((key, v.clone()));
            }
        }
        q
    }
}

fn event_path(webhook_id: &str, event_id: &str) -> String {
    format!("/webhooks/{}/events/{}", seg(webhook_id), seg(event_id))
}

impl WebhooksSvc {
    /// What an endpoint was sent, one event per message id.
    /// `GET /webhooks/:id/events`
    pub async fn list_events(
        &self,
        webhook_id: &str,
        params: Option<ListWebhookEventsParams>,
    ) -> Result<ListResponse<WebhookEvent>> {
        let path = format!("/webhooks/{}/events", seg(webhook_id));
        let query = params.map(|p| p.to_query()).unwrap_or_default();
        let req = self.config.request(Method::GET, &path).query(&query);
        self.config.send(req).await
    }

    /// One event with the payload that was sent.
    /// `GET /webhooks/:id/events/:event_id`
    pub async fn get_event(&self, webhook_id: &str, event_id: &str) -> Result<WebhookEvent> {
        self.config
            .send(
                self.config
                    .request(Method::GET, &event_path(webhook_id, event_id)),
            )
            .await
    }

    /// Every try at delivering one event, oldest first.
    /// `GET /webhooks/:id/events/:event_id/attempts`
    pub async fn list_event_attempts(
        &self,
        webhook_id: &str,
        event_id: &str,
    ) -> Result<ListResponse<WebhookEventAttempt>> {
        let path = format!("{}/attempts", event_path(webhook_id, event_id));
        self.config
            .send(self.config.request(Method::GET, &path))
            .await
    }

    /// Send one event again now (same payload and id, one attempt, no
    /// automatic retries). A disabled endpoint, one that no longer listens for
    /// the type, or a test event is a `422 validation_error`. When the
    /// endpoint does not take the replay, the call returns
    /// [`Error::Api`](crate::Error::Api) named `webhook_delivery_failed`
    /// (`422`) whose `body` holds `delivered: false`, the new `attempt` and
    /// the `event`.
    /// `POST /webhooks/:id/events/:event_id/replay`
    pub async fn replay_event(
        &self,
        webhook_id: &str,
        event_id: &str,
    ) -> Result<WebhookEventReplay> {
        let path = format!("{}/replay", event_path(webhook_id, event_id));
        self.config
            .send(self.config.request(Method::POST, &path))
            .await
    }
}

//! `inboxes.import` — file mail sent to an inbox's address that is not in it
//! yet into its conversations.

use reqwest::Method;
use serde::Deserialize;

use crate::services::inboxes::{inbox_path, InboxesSvc};
use crate::types::Result;

/// `{ object: "inbox_import", inbox_id, imported, more }` returned by
/// `inboxes.import`.
#[derive(Debug, Clone, Deserialize)]
pub struct InboxImportResult {
    /// `inbox_import`.
    pub object: String,
    pub inbox_id: String,
    /// How many messages this call filed into the inbox.
    #[serde(default)]
    pub imported: u64,
    /// `true` while mail is left to import: call `import` again.
    #[serde(default)]
    pub more: bool,
}

impl InboxesSvc {
    /// File mail sent to the inbox's address that is not in it yet — mail
    /// from before the inbox existed, and anything the live filing missed —
    /// into its conversations. Each call files what fits in a few seconds;
    /// call again while [`InboxImportResult::more`] is `true`. Safe to repeat:
    /// mail already in the inbox is skipped. `POST /inboxes/:id/import`
    pub async fn import(&self, inbox_id: &str) -> Result<InboxImportResult> {
        let path = format!("{}/import", inbox_path(inbox_id));
        self.config
            .send(self.config.request(Method::POST, &path))
            .await
    }
}

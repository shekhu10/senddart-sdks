//! `senddart.account` — the account the API key belongs to.

use std::sync::Arc;

use reqwest::Method;
use serde::Deserialize;

use crate::client::Config;
use crate::types::Result;

/// The account behind the API key (`GET /user`).
#[derive(Debug, Clone, Deserialize)]
pub struct Account {
    pub id: i64,
    pub email: String,
    /// The plan limits are enforced at right now — lapse-aware, so a paid
    /// plan whose `plan_expires_at` has passed reads as the free plan.
    pub plan: String,
    /// The plan on record (what was purchased), regardless of lapse.
    pub stored_plan: Option<String>,
    pub plan_expires_at: Option<String>,
    /// `active` | `suspended` | `closed`.
    pub account_status: String,
    /// IANA timezone name, when set.
    pub timezone_name: Option<String>,
    /// UTC offset in minutes, when set.
    pub timezone_offset: Option<i64>,
    pub created_at: Option<String>,
}

/// `senddart.account`.
#[derive(Clone, Debug)]
pub struct AccountSvc {
    config: Arc<Config>,
}

impl AccountSvc {
    pub(crate) fn new(config: Arc<Config>) -> Self {
        Self { config }
    }

    /// Retrieve the account the API key belongs to (read scope). `GET /user`
    pub async fn get(&self) -> Result<Account> {
        self.config
            .send(self.config.request(Method::GET, "/user"))
            .await
    }
}

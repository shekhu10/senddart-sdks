//! `senddart.usage` — the account's usage meters and limits.

use std::sync::Arc;

use reqwest::Method;
use serde::Deserialize;

use crate::client::Config;
use crate::types::{PlanRef, Result};

/// One allowance. `limit` is `None` when it is unlimited.
#[derive(Debug, Clone, Deserialize)]
pub struct UsageMeter {
    #[serde(default)]
    pub used: u64,
    pub limit: Option<u64>,
}

/// An email allowance; `received` counts inbound mail in the same window.
#[derive(Debug, Clone, Deserialize)]
pub struct UsageMailMeter {
    #[serde(default)]
    pub used: u64,
    pub limit: Option<u64>,
    #[serde(default)]
    pub received: u64,
}

/// The transactional plan and its meters.
#[derive(Debug, Clone, Deserialize)]
pub struct UsageTransactional {
    pub plan: PlanRef,
    pub monthly: UsageMailMeter,
    pub daily: UsageMailMeter,
    /// `None` on accounts without a webhook-endpoint allowance.
    pub webhook_endpoints: Option<UsageMeter>,
}

/// The marketing plan and its meters.
#[derive(Debug, Clone, Deserialize)]
pub struct UsageMarketing {
    pub plan: PlanRef,
    pub contacts: UsageMeter,
    pub segments: UsageMeter,
    /// `unlimited`.
    pub broadcasts: String,
}

/// Account-wide meters.
#[derive(Debug, Clone, Deserialize)]
pub struct UsageTeam {
    pub ai_credits: UsageMeter,
    pub automation_runs: UsageMeter,
    pub domains: UsageMeter,
    pub inboxes: UsageMeter,
    /// How long email data is kept.
    pub retention_days: Option<u64>,
}

/// `GET /usage` — one shape under every billing model.
#[derive(Debug, Clone, Deserialize)]
pub struct Usage {
    /// `usage`.
    pub object: String,
    pub transactional: UsageTransactional,
    pub marketing: UsageMarketing,
    pub team: UsageTeam,
}

/// `senddart.usage`.
#[derive(Clone, Debug)]
pub struct UsageSvc {
    config: Arc<Config>,
}

impl UsageSvc {
    pub(crate) fn new(config: Arc<Config>) -> Self {
        Self { config }
    }

    /// The account's usage meters (any key that can read). `GET /usage`
    pub async fn get(&self) -> Result<Usage> {
        self.config
            .send(self.config.request(Method::GET, "/usage"))
            .await
    }
}

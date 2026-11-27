// 1.1.0 phase-2 types: suppressions, email metrics and share links, webhook
// event history, API-key lifecycle, campaign recipients and clicked links,
// automation run cancel and account usage. Inbox types are in ./inbox_types.
// 1.3.0 adds the sending capacity read (`reputation.get()`).
import type {
  ApiKey, PaginationParams, NextStage, ReputationReason, ReputationCause, ReputationLiftedBy,
} from './types';

// ---- Emails ----

/** `emails.share()`: a public, read-only link to one sent email (48 hours). */
export interface EmailShare {
  object: 'email_share';
  email_id: string;
  /** The link. It is in this response only; creating a new one revokes the previous link. */
  url: string;
  expires_at: string;
}

/** A split of `emails.metrics()`. `broadcast` is accepted as `campaign`. */
export type EmailMetricDimension = 'period' | 'domain' | 'campaign';

/** Params for `emails.metrics()`. Every field is optional. */
export interface EmailMetricsParams {
  /** First UTC day, `YYYY-MM-DD`. Default: six days before `end_date`. */
  start_date?: string;
  /** Last UTC day (inclusive), `YYYY-MM-DD`. Default: today. A window is at most 92 days. */
  end_date?: string;
  /** Split the counts by day (`period`), sending domain and/or campaign. Default: one total row. */
  dimensions?: EmailMetricDimension | 'broadcast' | Array<EmailMetricDimension | 'broadcast'>;
  /** Only these sending domains (ids). */
  domain_id?: string | string[];
  /** Only these campaigns (ids). */
  campaign_id?: string | string[];
  /** Alias of `campaign_id` (Resend's name). */
  broadcast_id?: string | string[];
}

/** One row of `emails.metrics()`. The key fields are present when that dimension was asked for. */
export interface EmailMetricsRow {
  period?: string | null;
  domain_id?: string | null;
  campaign_id?: string | null;
  sent: number;
  delivered: number;
  delivery_delayed: number;
  opened: number;
  clicked: number;
  bounced: number;
  complained: number;
  failed: number;
}

/** `emails.metrics()` result. */
export interface EmailMetrics {
  object: 'list';
  start_date: string;
  end_date: string;
  dimensions: EmailMetricDimension[];
  data: EmailMetricsRow[];
}

// ---- Suppressions ----

/** Why an address is on the suppression list. */
export type SuppressionOrigin = 'bounce' | 'complaint' | 'manual' | 'unsubscribe';

export interface Suppression {
  object: 'suppression';
  /** A number as text. */
  id: string;
  email: string;
  origin: SuppressionOrigin;
  /** The sending domain the row applies to; `null` = account-wide. */
  domain: string | null;
  created_at: string;
}

/** Params for `suppressions.list()`: cursor pagination (suppression ids) plus filters. */
export interface ListSuppressionsParams extends PaginationParams {
  origin?: SuppressionOrigin;
  /** Substring of the address. */
  search?: string;
  /** ISO 8601. */
  created_after?: string;
  /** ISO 8601. */
  created_before?: string;
}

export interface CreateSuppressionOptions { email: string }
/** Up to 1,000 addresses. */
export interface BatchAddSuppressionsOptions { emails: string[] }
/** Up to 1,000 entries in total; send `ids`, `emails` or both. */
export interface BatchRemoveSuppressionsOptions { ids?: string[]; emails?: string[] }

/** An address `suppressions.batchAdd()` did not add, and why. */
export interface SuppressionSkipped { email: string; reason: 'invalid' | 'duplicate' | 'already_listed' }
export interface SuppressionBatchAddResult { object: 'list'; data: Suppression[]; skipped: SuppressionSkipped[] }
export interface SuppressionBatchRemoveResult { object: 'list'; data: Suppression[] }
export interface SuppressionRemoved { object: 'suppression'; id: string; email: string; deleted: true }

// ---- Webhook event history ----

export type WebhookEventStatus = 'delivered' | 'failed' | 'retrying';

/**
 * The JSON body that was posted to the endpoint for an event — exactly what
 * your handler received: `{ type, created_at, data }`.
 */
export interface WebhookEventPayload {
  /** The event name, e.g. `email.delivered`. */
  type: string;
  created_at: string;
  data: Record<string, unknown>;
  [k: string]: unknown;
}

/**
 * One event sent (or being sent) to a webhook endpoint. `id` is the message id
 * (`msg_…`, the `svix-id` header). `payload` is present on `webhooks.getEvent()`
 * and on a replay.
 */
export interface WebhookEventRecord {
  object: 'webhook_event';
  id: string;
  webhook_id: string;
  /** The event name, e.g. `email.delivered`. */
  type: string;
  status: WebhookEventStatus;
  attempts: number;
  response_status: number | null;
  error: string | null;
  created_at: string;
  last_attempt_at: string;
  /** The posted body, `{ type, created_at, data }` (the event's own fields are under `data`). */
  payload?: WebhookEventPayload | null;
}

/** Params for `webhooks.listEvents()`. Pages forward only. */
export interface ListWebhookEventsParams {
  /** 1–100, default 20. */
  limit?: number;
  /** The last event id (`msg_…`) of the previous page. */
  after?: string;
  status?: WebhookEventStatus;
  /** One event name, e.g. `email.bounced`. */
  type?: string;
}

export interface WebhookEventAttempt {
  object: 'webhook_event_attempt';
  id: string;
  event_id: string;
  attempt: number;
  status: 'succeeded' | 'failed';
  response_status: number | null;
  error: string | null;
  created_at: string;
}

/**
 * `webhooks.replayEvent()` when the endpoint took the event (HTTP 200): the new
 * attempt and the event as it stands after it. A FAILED replay is the error
 * `webhook_delivery_failed` (422), which carries these same fields with
 * `delivered: false`.
 */
export interface WebhookEventReplay {
  object: 'webhook_event_replay';
  id: string;
  /** `true` on a result. */
  delivered?: boolean;
  attempt: WebhookEventAttempt;
  event: WebhookEventRecord;
}

// ---- API keys ----

/** Body for `apiKeys.create()`. Needs a full-access key (a sending-only key gets `401 restricted_api_key`). */
export interface CreateApiKeyOptions {
  /** Required, at most 50 characters. */
  name: string;
  /** Default `full_access`. */
  permission?: 'full_access' | 'sending_access';
  /** Restrict a `sending_access` key to one domain. Send this or `domain_ids`, not both. */
  domain_id?: string;
  /** Restrict a `sending_access` key to these domains. */
  domain_ids?: string[] | null;
}

/** `apiKeys.create()` result. `token` is the full secret, returned only here. */
export interface CreatedApiKey {
  object: 'api_key';
  id: string;
  token: string;
  domain_id: string | null;
  domain_ids: string[] | null;
}

/** Body for `apiKeys.update()`: at least one field. `domain_ids: null` clears a restriction. */
export interface UpdateApiKeyOptions {
  name?: string;
  permission?: 'full_access' | 'sending_access';
  domain_id?: string;
  domain_ids?: string[] | null;
}

/** `apiKeys.update()` result: the key as `apiKeys.list()` shows it. */
export type UpdatedApiKey = ApiKey & { object: 'api_key' };

// ---- Campaigns ----

export type CampaignRecipientType = 'delivered' | 'opened' | 'clicked' | 'bounced' | 'complained' | 'failed' | 'suppressed';

/** Params for `campaigns.recipients()`. */
export interface ListCampaignRecipientsParams {
  /** Only recipients with this outcome. */
  type?: CampaignRecipientType;
  /** 1–100, default 20. */
  limit?: number;
  /** The `id` of the last recipient of the previous page. */
  after?: string;
}

export interface CampaignRecipient {
  object: 'campaign_recipient';
  id: string;
  email: string;
  contact_id: string | null;
  status: string;
  sent_at: string | null;
  opened_at: string | null;
  clicked_at: string | null;
  open_count: number;
  click_count: number;
}

/** Params for `campaigns.clickedLinks()`. */
export interface ListCampaignClickedLinksParams {
  /** 1–100, default 50. */
  limit?: number;
}

export interface CampaignLink { object: 'campaign_link'; url: string; clicks: number }
export interface CampaignClickedLinks { object: 'list'; data: CampaignLink[] }

// ---- Automations ----

/** `automations.cancelRun()`: `cancelled: false` (and the run's own status) when it had already finished. */
export interface AutomationRunCancelResult {
  object: 'automation_run';
  id: string;
  automation_id: string;
  status: string;
  cancelled: boolean;
}

// ---- Usage ----

/** A meter. `limit: null` means unlimited. */
export interface UsageMeter { used: number; limit: number | null }
export interface UsagePlan { id: string; name: string }

/** `usage.get()`: the account's meters and limits. */
export interface Usage {
  object: 'usage';
  transactional: {
    plan: UsagePlan;
    monthly: UsageMeter & { received: number };
    daily: UsageMeter & { received: number };
    /** `null` on accounts without a webhook-endpoint limit. */
    webhook_endpoints: UsageMeter | null;
  };
  marketing: {
    plan: UsagePlan;
    contacts: UsageMeter;
    segments: UsageMeter;
    broadcasts: 'unlimited';
  };
  team: {
    ai_credits: UsageMeter;
    automation_runs: UsageMeter;
    domains: UsageMeter;
    inboxes: UsageMeter;
    retention_days: number;
  };
}

// ---- Reputation (1.3.0) ----

/** An hourly or daily sending window. `limit: null` means no limit (then `remaining` is `null` too). */
export interface CapacityWindow {
  limit: number | null;
  used: number;
  remaining: number | null;
  /** When the window frees up again (ISO 8601), or `null`. */
  resets_at: string | null;
}

/** A capacity status. Known values: `healthy`, `watch`, `throttled`, `paused`, `blocked`. */
export type SendingCapacityStatus = 'healthy' | 'watch' | 'throttled' | 'paused' | 'blocked' | (string & {});

/** The sending capacity of the account (`scope: 'account'`) or one sending domain (`scope: 'domain'`). */
export interface SendingCapacityScope {
  scope: 'account' | 'domain' | (string & {});
  /** Present only for `scope: 'domain'`. */
  domain_id?: string;
  /** Present only for `scope: 'domain'`. */
  domain_name?: string;
  /** Present only for `scope: 'domain'`. */
  domain_key?: string;
  status: SendingCapacityStatus;
  /** Short label, e.g. `Warming up`. */
  label: string;
  /** One sentence describing the current limits. */
  summary: string;
  reason: ReputationReason | null;
  cause: ReputationCause | null;
  /** The warm-up stage. */
  stage: number;
  max_stage: number;
  /** Whether mail can be sent right now. */
  sending: boolean;
  hourly: CapacityWindow;
  daily: CapacityWindow;
  /** The next warm-up stage and progress toward it; `null` when none applies. */
  next_stage: NextStage | null;
  lifted_by: ReputationLiftedBy | null;
  /** One sentence saying when the limit lifts. */
  lifts_when: string | null;
  /** ISO 8601 time of the first send; `null` before it. */
  first_send_at: string | null;
}

/** `reputation.get()`: how much the account and each sending domain may send now. */
export interface SendingCapacity {
  object: 'sending_capacity';
  account: SendingCapacityScope;
  domains: SendingCapacityScope[];
  support_email: string;
}

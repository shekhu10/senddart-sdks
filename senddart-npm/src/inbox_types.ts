// Inboxes API types (1.1.0): inboxes, labels, threads and their emails,
// drafts and the AI agent settings. Shapes follow app/api/inboxes/**.
import type { PaginationParams } from './types';

/** How mail reaches an inbox: a platform address you forward to, or the domain's MX. */
export type InboxReceiving = 'forward' | 'ready' | 'pending' | 'off';
export type InboxViewMode = 'list' | 'grouped' | 'board' | 'swimlanes' | 'cards';

export interface Inbox {
  object: 'inbox';
  id: string;
  address: string;
  name: string | null;
  from_name: string | null;
  view_mode: InboxViewMode;
  domain_id: string;
  domain: string | null;
  receiving: InboxReceiving;
  /**
   * The status of the address's domain in this workspace (`verified`,
   * `partially_verified`, `pending`, `failed`, `revoked`, …), or `null` when the
   * workspace no longer has the domain — the reason mail or sending stopped.
   */
  domain_status?: string | null;
  /** The address to forward an existing mailbox to, when `receiving` is `forward`. */
  forward_address: string | null;
  unread: number;
  drafts: number;
  last_received_at: string | null;
  created_at: string | null;
}

/**
 * Body for `inboxes.create()`: `email_address`, or `local` plus `domain_id`.
 * The domain must be verified for sending.
 */
export interface CreateInboxOptions {
  /** The full address, e.g. `support@example.com`. */
  email_address?: string;
  /** The part before `@`, with `domain_id`. */
  local?: string;
  domain_id?: string;
  name?: string;
  /** The name recipients see on mail sent from the inbox. */
  from_name?: string;
  /** Required only when the domain does not receive mail yet. */
  receiving?: 'domain' | 'forward';
}

export interface UpdateInboxOptions {
  name?: string | null;
  from_name?: string | null;
  view_mode?: InboxViewMode;
}

export interface InboxDeleted { object: 'inbox'; id: string; deleted: true }

/** Params for the inbox lists that page with `limit` / `after` / `before`. */
export type ListInboxesParams = PaginationParams;

// ---- Labels ----

export type InboxLabelColor = 'gray' | 'red' | 'orange' | 'amber' | 'green' | 'teal' | 'blue' | 'violet' | 'pink';

export interface InboxLabel {
  object: 'inbox_label';
  id: string;
  inbox_id: string;
  name: string;
  color: InboxLabelColor | (string & {});
  /** How many threads carry it. */
  threads: number;
}

/** Names are unique per inbox, ignoring case. `color` defaults to gray. */
export interface CreateInboxLabelOptions { name: string; color?: InboxLabelColor }
export interface UpdateInboxLabelOptions { name?: string; color?: InboxLabelColor }
export interface InboxLabelDeleted { object: 'inbox_label'; id: string; inbox_id: string; deleted: true }

// ---- Threads ----

/** Where a thread is filed. `sent` is a list view only (threads made only of mail you sent). */
export type InboxFolder = 'inbox' | 'archive' | 'spam' | 'trash';

export interface InboxThread {
  object: 'inbox_thread';
  id: string;
  inbox_id: string;
  subject: string | null;
  snippet: string;
  /** `a` = address, `n` = display name. */
  participants: Array<{ a: string; n?: string | null }>;
  folder: InboxFolder | (string & {});
  unread: boolean;
  /** The teammate it is assigned to, or `null`. */
  assignee: string | null;
  /** How many messages it has. */
  messages: number;
  /** True when every message is one you sent. */
  sent_only: boolean;
  has_attachments: boolean;
  has_draft: boolean;
  labels: Array<{ id: string; name: string; color: string }>;
  /** Board column id, or `null`. */
  column: string | null;
  last_message_at: string | null;
  trashed_at: string | null;
}

/**
 * Params for `inboxes.threads.list()` and `.search()`. Pages forward only
 * (`after` = the last thread id; `before` is refused).
 */
export interface ListInboxThreadsParams {
  /** `inbox` (default), `sent`, `archive`, `spam` or `trash`. */
  folder?: InboxFolder | 'sent';
  /** Only threads carrying this label id. */
  label?: string;
  /**
   * Search words and operators: `from:` `to:` `label:` `has:attachment`
   * `is:unread` `is:assigned` `after:YYYY-MM-DD` `before:YYYY-MM-DD`.
   */
  query?: string;
  /** Addresses (sent comma-separated). */
  from?: string | string[];
  to?: string | string[];
  /** Last activity on or after this day, `YYYY-MM-DD`. */
  start_date?: string;
  /** Last activity before this day, `YYYY-MM-DD`. */
  end_date?: string;
  unread?: boolean;
  /** 1–100, default 20. */
  limit?: number;
  after?: string;
}

/** Params for `inboxes.threads.search()`: the same list, across Inbox, Sent and Archive unless `folder` is spam or trash. */
export type SearchInboxThreadsParams = ListInboxThreadsParams;

/**
 * Params for `inboxes.threads.listEmails()`. Pages forward only, oldest
 * first (`after` = the last email `id` of the previous page; `before` is
 * refused).
 */
export interface ListInboxThreadEmailsParams {
  /** 1–100, default 100. */
  limit?: number;
  after?: string;
}

/** Body for `inboxes.threads.update()`. Send `read` or `unread`, not both. */
export interface UpdateInboxThreadOptions {
  folder?: InboxFolder;
  read?: boolean;
  unread?: boolean;
  /** A teammate's address, or `null` to unassign. */
  assignee?: string | null;
}

/** `{ labels: [label ids] }`. Adding needs at least one; setting `[]` clears them. */
export interface AddInboxThreadLabelsOptions { labels: string[] }
export interface SetInboxThreadLabelsOptions { labels: string[] }

/** `inboxes.threads.remove()`: a thread not in Trash moves there (`deleted: false`); one in Trash is removed for good. */
export interface InboxThreadDeleted { object: 'inbox_thread'; id: string; inbox_id: string; deleted: boolean; folder: string }

// ---- Thread emails ----

export interface InboxEmailAttachment {
  id: string;
  filename: string | null;
  content_type: string | null;
  size: number;
  /** API path to download a received file; `null` for mail you sent. */
  url: string | null;
}

/** One message of a thread. */
export interface InboxEmail {
  object: 'inbox_email';
  id: string;
  inbox_id: string;
  thread_id: string;
  direction: 'in' | 'out';
  /** The message's id under Emails (received or sent). */
  source_id: string;
  /** False when the message was deleted from Emails or aged out of retention. */
  stored: boolean;
  from: string | null;
  from_name: string | null;
  reply_to: string | null;
  to: string[];
  cc: string[];
  bcc: string[];
  subject: string | null;
  html: string | null;
  text: string | null;
  message_id: string | null;
  /** Failed the spam check on arrival. */
  flagged: boolean;
  /** Delivery state of mail you sent; `null` for received mail. */
  status: string | null;
  error: string | null;
  attachments: InboxEmailAttachment[];
  created_at: string | null;
}

/** An attachment on a reply or forward: as on `emails.send` (`content` or `path`). */
export interface InboxAnswerAttachment {
  filename: string;
  content?: string;
  path?: string;
  content_type?: string;
  [k: string]: unknown;
}

/**
 * Body for `inboxes.threads.reply()`: `html` or `text` (or attachments). Goes
 * to the sender (everyone with `reply_all`) unless `to` is given.
 */
export interface ReplyInboxThreadEmailOptions {
  html?: string;
  text?: string;
  to?: string | string[];
  cc?: string | string[];
  bcc?: string | string[];
  /** Defaults to `Re: ` and the original subject. */
  subject?: string;
  reply_all?: boolean;
  /** At most 20. */
  attachments?: InboxAnswerAttachment[];
}

/** Body for `inboxes.threads.forward()`: `to` is required. */
export interface ForwardInboxThreadEmailOptions {
  to: string | string[];
  cc?: string | string[];
  bcc?: string | string[];
  subject?: string;
  html?: string;
  text?: string;
  attachments?: InboxAnswerAttachment[];
}

/** What a reply, forward or draft send answers. */
export interface InboxSendResult {
  object: 'email';
  id: string;
  inbox_id: string;
  thread_id: string;
  /** Recipients left out because they are on the suppression list (always present from the current API; `[]` when none). */
  suppressed?: string[];
  /** The original message's files that could not be attached (a forward); present only when some were skipped. */
  skipped_attachments?: string[];
}

/** What `inboxes.import()` answers. Call again while `more` is `true`. */
export interface InboxImportResult {
  object: 'inbox_import';
  inbox_id: string;
  /** Messages filed into the inbox by this call. */
  imported: number;
  /** More mail is waiting: call `inboxes.import()` again. */
  more: boolean;
}

// ---- Drafts ----

export type InboxDraftMode = 'compose' | 'reply' | 'reply_all' | 'forward';

export interface InboxDraft {
  object: 'inbox_draft';
  id: string;
  inbox_id: string;
  mode: InboxDraftMode;
  thread_id: string | null;
  /** The thread email it answers, or `null` for a new message. */
  reply_to_id: string | null;
  to: string[];
  cc: string[];
  bcc: string[];
  subject: string;
  html: string;
  text: string;
  attachments: Array<{ id: string; filename: string; content_type: string | null; size: number }>;
  author: string | null;
  updated_at: string | null;
}

/** A draft attachment: base64 `content` (no `path`); up to 3 MB in total. */
export interface InboxDraftAttachment { filename: string; content: string; content_type?: string }

/**
 * Body for `inboxes.drafts.create()`. `mode` defaults to `compose`; every other
 * mode needs `email_id`. A message has one open answer: asking again returns it.
 */
export interface CreateInboxDraftOptions {
  mode?: InboxDraftMode;
  /** The thread email being answered (not for compose). */
  email_id?: string;
  to?: string | string[];
  cc?: string | string[];
  bcc?: string | string[];
  subject?: string;
  html?: string;
  text?: string;
  attachments?: InboxDraftAttachment[];
}

/** Body for `inboxes.drafts.update()`: any of to, cc, bcc, subject, html, text. */
export interface UpdateInboxDraftOptions {
  to?: string | string[];
  cc?: string | string[];
  bcc?: string | string[];
  subject?: string | null;
  html?: string | null;
  text?: string | null;
}

export interface InboxDraftDeleted { object: 'inbox_draft'; id: string; inbox_id: string; deleted: true }

// ---- Agent ----

export type InboxAgentAction = 'draft_reply' | 'apply_label' | 'assign' | 'archive' | 'mark_spam' | 'forward';

/** 0–100 each: `length` 0 concise … 100 expanded; `register` 0 professional … 100 casual. */
export interface InboxAgentTone { length?: number; register?: number }

export interface InboxAgent {
  object: 'inbox_agent';
  inbox_id: string;
  instructions: string;
  actions: InboxAgentAction[];
  tone: { length: number; register: number };
  available_actions: InboxAgentAction[];
  updated_at: string | null;
}

/** Body for `inboxes.agent.update()`: change any part; the rest is kept. */
export interface UpdateInboxAgentOptions {
  /** Up to 4,000 characters. */
  instructions?: string;
  actions?: InboxAgentAction[];
  tone?: InboxAgentTone;
}

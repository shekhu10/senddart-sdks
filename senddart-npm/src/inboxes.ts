// Inboxes — `mb.inboxes` with `labels`, `threads`, `drafts` and `agent`.
// Calls /inboxes/**. Reads need read access; changes need a full-access key;
// replies, forwards and draft sends need write AND send scope.
import type { HttpClient } from './client';
import type { ListResponse, PaginationParams, RequestOptions, Result } from './types';
import type {
  Inbox, CreateInboxOptions, UpdateInboxOptions, InboxDeleted,
  InboxLabel, CreateInboxLabelOptions, UpdateInboxLabelOptions, InboxLabelDeleted,
  InboxThread, ListInboxThreadsParams, SearchInboxThreadsParams, ListInboxThreadEmailsParams, UpdateInboxThreadOptions,
  AddInboxThreadLabelsOptions, SetInboxThreadLabelsOptions, InboxThreadDeleted,
  InboxEmail, ReplyInboxThreadEmailOptions, ForwardInboxThreadEmailOptions, InboxSendResult, InboxImportResult,
  InboxDraft, CreateInboxDraftOptions, UpdateInboxDraftOptions, InboxDraftDeleted,
  InboxAgent, UpdateInboxAgentOptions,
} from './inbox_types';
import { p, paginate, qs, setAll } from './query';

const THREAD_QUERY = ['folder', 'label', 'query', 'from', 'to', 'start_date', 'end_date', 'unread', 'limit', 'after'] as const;

/** An inbox's labels — `mb.inboxes.labels`. */
class InboxLabels {
  constructor(private readonly http: HttpClient) {}
  /** Create a label. POST /inboxes/:id/labels */
  create(inboxId: string, payload: CreateInboxLabelOptions): Promise<Result<InboxLabel>> {
    return this.http.request('POST', p`/inboxes/${inboxId}/labels`, payload);
  }
  /** Every label, by name, with how many threads carry it. GET /inboxes/:id/labels */
  list(inboxId: string, params?: PaginationParams): Promise<Result<ListResponse<InboxLabel>>> {
    return this.http.request('GET', p`/inboxes/${inboxId}/labels` + paginate(params));
  }
  /** Change `name` and/or `color`. PATCH /inboxes/:id/labels/:labelId */
  update(inboxId: string, labelId: string, payload: UpdateInboxLabelOptions): Promise<Result<InboxLabel>> {
    return this.http.request('PATCH', p`/inboxes/${inboxId}/labels/${labelId}`, payload);
  }
  /** Delete a label; it comes off every thread, the threads stay. DELETE /inboxes/:id/labels/:labelId */
  remove(inboxId: string, labelId: string): Promise<Result<InboxLabelDeleted>> {
    return this.http.request('DELETE', p`/inboxes/${inboxId}/labels/${labelId}`);
  }
}

/** Conversations and their emails — `mb.inboxes.threads`. */
class InboxThreads {
  constructor(private readonly http: HttpClient) {}
  /**
   * One page of conversations, most recently active first. Pages forward only:
   * `after` = the last thread id. GET /inboxes/:id/threads
   */
  list(inboxId: string, params?: ListInboxThreadsParams): Promise<Result<ListResponse<InboxThread>>> {
    return this.http.request('GET', p`/inboxes/${inboxId}/threads` + qs(setAll(new URLSearchParams(), params, THREAD_QUERY)));
  }
  /**
   * The same list under a search: across Inbox, Sent and Archive unless
   * `folder` is spam or trash. GET /inboxes/:id/threads/search
   */
  search(inboxId: string, params: SearchInboxThreadsParams): Promise<Result<ListResponse<InboxThread>>> {
    return this.http.request('GET', p`/inboxes/${inboxId}/threads/search` + qs(setAll(new URLSearchParams(), params, THREAD_QUERY)));
  }
  /** One conversation. GET /inboxes/:id/threads/:threadId */
  get(inboxId: string, threadId: string): Promise<Result<InboxThread>> {
    return this.http.request('GET', p`/inboxes/${inboxId}/threads/${threadId}`);
  }
  /** File, mark read/unread or assign. PATCH /inboxes/:id/threads/:threadId */
  update(inboxId: string, threadId: string, payload: UpdateInboxThreadOptions): Promise<Result<InboxThread>> {
    return this.http.request('PATCH', p`/inboxes/${inboxId}/threads/${threadId}`, payload);
  }
  /**
   * Move a thread to Trash (`deleted: false`); one already in Trash is removed
   * for good (`deleted: true`). The mail stays under Emails.
   * DELETE /inboxes/:id/threads/:threadId
   */
  remove(inboxId: string, threadId: string): Promise<Result<InboxThreadDeleted>> {
    return this.http.request('DELETE', p`/inboxes/${inboxId}/threads/${threadId}`);
  }
  /** Add labels of this inbox. POST /inboxes/:id/threads/:threadId/labels */
  addLabels(inboxId: string, threadId: string, payload: AddInboxThreadLabelsOptions): Promise<Result<InboxThread>> {
    return this.http.request('POST', p`/inboxes/${inboxId}/threads/${threadId}/labels`, payload);
  }
  /** Make these the thread's only labels; `[]` clears them. PUT /inboxes/:id/threads/:threadId/labels */
  setLabels(inboxId: string, threadId: string, payload: SetInboxThreadLabelsOptions): Promise<Result<InboxThread>> {
    return this.http.request('PUT', p`/inboxes/${inboxId}/threads/${threadId}/labels`, payload);
  }
  /** Take one label off the thread. DELETE /inboxes/:id/threads/:threadId/labels/:labelId */
  removeLabel(inboxId: string, threadId: string, labelId: string): Promise<Result<InboxThread>> {
    return this.http.request('DELETE', p`/inboxes/${inboxId}/threads/${threadId}/labels/${labelId}`);
  }
  /**
   * The thread's messages, oldest first, up to `limit` (1–100, default 100)
   * per page. While `has_more` is true, call again with `after` = the last
   * email's `id`. GET /inboxes/:id/threads/:threadId/emails
   */
  listEmails(inboxId: string, threadId: string, params?: ListInboxThreadEmailsParams): Promise<Result<ListResponse<InboxEmail>>> {
    return this.http.request('GET', p`/inboxes/${inboxId}/threads/${threadId}/emails` + qs(setAll(new URLSearchParams(), params, ['limit', 'after'])));
  }
  /** One message of the thread. GET /inboxes/:id/threads/:threadId/emails/:emailId */
  getEmail(inboxId: string, threadId: string, emailId: string): Promise<Result<InboxEmail>> {
    return this.http.request('GET', p`/inboxes/${inboxId}/threads/${threadId}/emails/${emailId}`);
  }
  /**
   * Reply from the inbox address, threaded and quoting the original. Honours an
   * `idempotencyKey`. The answer's `suppressed` lists recipients left out
   * because they are on the suppression list.
   * POST /inboxes/:id/threads/:threadId/emails/:emailId/reply
   */
  reply(inboxId: string, threadId: string, emailId: string, payload: ReplyInboxThreadEmailOptions, options?: RequestOptions): Promise<Result<InboxSendResult>> {
    return this.http.request('POST', p`/inboxes/${inboxId}/threads/${threadId}/emails/${emailId}/reply`, payload, options);
  }
  /**
   * Forward a message (`to` required); its received files are attached. Honours
   * an `idempotencyKey`. The answer's `suppressed` lists recipients left out
   * (suppression list) and `skipped_attachments` any original file that could
   * not be attached. POST /inboxes/:id/threads/:threadId/emails/:emailId/forward
   */
  forward(inboxId: string, threadId: string, emailId: string, payload: ForwardInboxThreadEmailOptions, options?: RequestOptions): Promise<Result<InboxSendResult>> {
    return this.http.request('POST', p`/inboxes/${inboxId}/threads/${threadId}/emails/${emailId}/forward`, payload, options);
  }
}

/** Unsent messages — `mb.inboxes.drafts`. */
class InboxDrafts {
  constructor(private readonly http: HttpClient) {}
  /** Start a draft (compose, or an answer to `email_id`). POST /inboxes/:id/drafts */
  create(inboxId: string, payload: CreateInboxDraftOptions = {}): Promise<Result<InboxDraft>> {
    return this.http.request('POST', p`/inboxes/${inboxId}/drafts`, payload);
  }
  /** Unsent messages, most recently edited first. GET /inboxes/:id/drafts */
  list(inboxId: string, params?: PaginationParams): Promise<Result<ListResponse<InboxDraft>>> {
    return this.http.request('GET', p`/inboxes/${inboxId}/drafts` + paginate(params));
  }
  /** GET /inboxes/:id/drafts/:draftId */
  get(inboxId: string, draftId: string): Promise<Result<InboxDraft>> {
    return this.http.request('GET', p`/inboxes/${inboxId}/drafts/${draftId}`);
  }
  /** Change any of to, cc, bcc, subject, html, text. PATCH /inboxes/:id/drafts/:draftId */
  update(inboxId: string, draftId: string, payload: UpdateInboxDraftOptions): Promise<Result<InboxDraft>> {
    return this.http.request('PATCH', p`/inboxes/${inboxId}/drafts/${draftId}`, payload);
  }
  /** Discard a draft. DELETE /inboxes/:id/drafts/:draftId */
  remove(inboxId: string, draftId: string): Promise<Result<InboxDraftDeleted>> {
    return this.http.request('DELETE', p`/inboxes/${inboxId}/drafts/${draftId}`);
  }
  /**
   * Send the draft from the inbox address and remove it. Honours an
   * `idempotencyKey`. The answer's `suppressed` lists recipients left out
   * (suppression list), and `skipped_attachments` any original file of a
   * forward draft that could not be attached. POST /inboxes/:id/drafts/:draftId/send
   */
  send(inboxId: string, draftId: string, options?: RequestOptions): Promise<Result<InboxSendResult>> {
    return this.http.request('POST', p`/inboxes/${inboxId}/drafts/${draftId}/send`, undefined, options);
  }
}

/** AI agent settings — `mb.inboxes.agent`. Settings only: the agent never acts on its own. */
class InboxAgentSettings {
  constructor(private readonly http: HttpClient) {}
  /** GET /inboxes/:id/agent (defaults until first saved) */
  get(inboxId: string): Promise<Result<InboxAgent>> {
    return this.http.request('GET', p`/inboxes/${inboxId}/agent`);
  }
  /** Change any part; the rest is kept. PATCH /inboxes/:id/agent */
  update(inboxId: string, payload: UpdateInboxAgentOptions): Promise<Result<InboxAgent>> {
    return this.http.request('PATCH', p`/inboxes/${inboxId}/agent`, payload);
  }
}

/** Shared inboxes — `mb.inboxes`. */
export class Inboxes {
  readonly labels: InboxLabels;
  readonly threads: InboxThreads;
  readonly drafts: InboxDrafts;
  readonly agent: InboxAgentSettings;
  constructor(private readonly http: HttpClient) {
    this.labels = new InboxLabels(http);
    this.threads = new InboxThreads(http);
    this.drafts = new InboxDrafts(http);
    this.agent = new InboxAgentSettings(http);
  }
  /**
   * Create an inbox on a domain verified for sending. When the domain does not
   * receive mail yet, pass `receiving: 'domain' | 'forward'`. POST /inboxes
   */
  create(payload: CreateInboxOptions): Promise<Result<Inbox>> {
    return this.http.request('POST', '/inboxes', payload);
  }
  /** Newest first. GET /inboxes */
  list(params?: PaginationParams): Promise<Result<ListResponse<Inbox>>> {
    return this.http.request('GET', `/inboxes${paginate(params)}`);
  }
  /** GET /inboxes/:id */
  get(inboxId: string): Promise<Result<Inbox>> {
    return this.http.request('GET', p`/inboxes/${inboxId}`);
  }
  /** Change `name`, `from_name` or `view_mode`. PATCH /inboxes/:id */
  update(inboxId: string, payload: UpdateInboxOptions): Promise<Result<Inbox>> {
    return this.http.request('PATCH', p`/inboxes/${inboxId}`, payload);
  }
  /**
   * File mail sent to the inbox's address that is not in it yet — mail from
   * before the inbox existed, and anything live filing missed — into its
   * conversations. Each call files what fits in a few seconds: call again while
   * `more` is `true`. Safe to repeat (mail already in the inbox is skipped).
   * Needs a full-access key. POST /inboxes/:id/import
   */
  import(inboxId: string): Promise<Result<InboxImportResult>> {
    return this.http.request('POST', p`/inboxes/${inboxId}/import`);
  }
  /** Delete the inbox with its threads, labels and drafts (the mail stays under Emails). DELETE /inboxes/:id */
  remove(inboxId: string): Promise<Result<InboxDeleted>> {
    return this.http.request('DELETE', p`/inboxes/${inboxId}`);
  }
}

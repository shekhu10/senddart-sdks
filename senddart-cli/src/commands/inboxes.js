'use strict';

const {
  CliError, collect, append, parseJson, clean, toInt, withPagination, pagination,
  readAttachments, ATTACHMENT_HELP, ATTACHMENT_URL_HELP,
} = require('../helpers');

/** Same rule and help text as `emails send --idempotency-key` (1-255 characters, server-validated). */
const IDEMPOTENCY_KEY_HELP = 'idempotency key for safe retries (1-255 characters)';

/** `inboxes import --all` stops after this many calls even if the API still says `more`. */
const MAX_IMPORT_CALLS = 1000;

/** Recipient and body flags shared by reply, forward and the draft commands. */
function withMessageFlags(cmd) {
  return cmd
    .option('--cc <address>', 'cc recipient (repeatable or comma-separated)', collect)
    .option('--bcc <address>', 'bcc recipient (repeatable or comma-separated)', collect)
    .option('--subject <subject>', 'subject line')
    .option('--html <html>', 'HTML body')
    .option('--text <text>', 'plain-text body');
}

function messageBody(opts) {
  return { to: opts.to, cc: opts.cc, bcc: opts.bcc, subject: opts.subject, html: opts.html, text: opts.text };
}

/** Thread list / search query flags. */
function withThreadQuery(cmd) {
  return cmd
    .option('--folder <folder>', 'inbox (default) | sent | archive | spam | trash')
    .option('--label <labelId>', 'only threads carrying this label id')
    .option('--query <text>', 'search words and operators: from: to: label: has:attachment is:unread after:YYYY-MM-DD before:YYYY-MM-DD')
    .option('--from <address>', 'from these addresses (repeatable or comma-separated)', collect)
    .option('--to <address>', 'to these addresses (repeatable or comma-separated)', collect)
    .option('--start-date <day>', 'last activity on or after this day, YYYY-MM-DD')
    .option('--end-date <day>', 'last activity before this day, YYYY-MM-DD')
    .option('--unread', 'only unread threads')
    .option('--read', 'only read threads')
    .option('--limit <n>', 'threads per page (1-100, default 20)')
    .option('--after <threadId>', 'the last thread id of the previous page');
}

function threadQuery(opts) {
  if (opts.unread && opts.read) throw new CliError('Provide only one of --unread or --read.');
  return clean({
    folder: opts.folder, label: opts.label, query: opts.query, from: opts.from, to: opts.to,
    start_date: opts.startDate, end_date: opts.endDate,
    unread: opts.unread ? true : opts.read ? false : undefined,
    limit: toInt(opts.limit, '--limit'), after: opts.after,
  });
}

function register({ group, leaf, act }) {
  const inboxes = group('inboxes', 'Manage shared inboxes, their threads, labels, drafts and agent settings');

  act(
    leaf(inboxes, 'create', 'Create an inbox on a domain verified for sending')
      .option('--email-address <address>', 'the full address, e.g. support@yourdomain.com')
      .option('--local <part>', 'the part before @ (with --domain-id)')
      .option('--domain-id <id>', 'the domain (with --local)')
      .option('--name <name>', 'display name for the inbox')
      .option('--from-name <name>', 'the name recipients see on mail sent from it')
      .option('--receiving <how>', "when the domain does not receive yet: 'domain' | 'forward'"),
    ({ client, opts }) => {
      if (!opts.emailAddress && !(opts.local && opts.domainId)) {
        throw new CliError('Provide --email-address, or --local with --domain-id.');
      }
      return client.inboxes.create(clean({
        email_address: opts.emailAddress, local: opts.local, domain_id: opts.domainId,
        name: opts.name, from_name: opts.fromName, receiving: opts.receiving,
      }));
    },
  );

  act(withPagination(leaf(inboxes, 'list', 'List inboxes, newest first')), ({ client, opts }) =>
    client.inboxes.list(pagination(opts)),
  );

  act(leaf(inboxes, 'get <inboxId>', 'Retrieve an inbox'), ({ client, args: [id] }) => client.inboxes.get(id));

  act(
    leaf(inboxes, 'update <inboxId>', 'Change an inbox name, from name or view')
      .option('--name <name>', 'display name')
      .option('--from-name <name>', 'the name recipients see')
      .option('--view-mode <mode>', 'list | grouped | board | swimlanes | cards'),
    ({ client, opts, args: [id] }) =>
      client.inboxes.update(id, clean({ name: opts.name, from_name: opts.fromName, view_mode: opts.viewMode })),
  );

  // Each call files what fits in a few seconds and says `more` when mail is
  // left. --all keeps calling until it is not (each call is safe to repeat:
  // mail already in the inbox is skipped), with a cap so a server that never
  // stops saying `more` cannot hold the shell forever.
  act(
    leaf(inboxes, 'import <inboxId>', "File mail sent to the inbox's address that is not in it yet (run again while more is true, or pass --all)")
      .option('--all', 'keep importing until nothing is left; prints the total imported'),
    async ({ client, opts, args: [id] }) => {
      let result = await client.inboxes.import(id);
      if (!opts.all) return result;
      let imported = 0;
      for (let calls = 1; ; calls += 1) {
        if (result.error) return result;
        imported += Number(result.data && result.data.imported) || 0;
        if (!result.data || !result.data.more || calls >= MAX_IMPORT_CALLS) {
          return { data: { ...result.data, imported } };
        }
        result = await client.inboxes.import(id);
      }
    },
  );

  act(
    leaf(inboxes, 'delete <inboxId>', 'Delete an inbox with its threads, labels and drafts (the mail stays under Emails)', {
      confirm: ({ args: [id] }) => `This would delete inbox ${id} with its threads, labels and drafts (the mail stays under Emails).`,
    }),
    ({ client, args: [id] }) => client.inboxes.remove(id),
  );

  // ---- labels ----
  const labels = inboxes.command('labels').description("Manage an inbox's labels");

  act(
    leaf(labels, 'create <inboxId>', 'Create a label')
      .requiredOption('--name <name>', 'label name (unique per inbox)')
      .option('--color <color>', 'gray | red | orange | amber | green | teal | blue | violet | pink'),
    ({ client, opts, args: [id] }) => client.inboxes.labels.create(id, clean({ name: opts.name, color: opts.color })),
  );

  act(withPagination(leaf(labels, 'list <inboxId>', 'List labels with their thread counts')), ({ client, opts, args: [id] }) =>
    client.inboxes.labels.list(id, pagination(opts)),
  );

  act(
    leaf(labels, 'update <inboxId> <labelId>', 'Rename or recolor a label')
      .option('--name <name>', 'new name')
      .option('--color <color>', 'new color'),
    ({ client, opts, args: [id, labelId] }) =>
      client.inboxes.labels.update(id, labelId, clean({ name: opts.name, color: opts.color })),
  );

  act(
    leaf(labels, 'delete <inboxId> <labelId>', 'Delete a label (it comes off every thread)'),
    ({ client, args: [id, labelId] }) => client.inboxes.labels.remove(id, labelId),
  );

  // ---- threads ----
  const threads = inboxes.command('threads').description("Manage an inbox's conversations and their emails");

  act(withThreadQuery(leaf(threads, 'list <inboxId>', 'One page of threads, most recently active first')),
    ({ client, opts, args: [id] }) => client.inboxes.threads.list(id, threadQuery(opts)));

  act(withThreadQuery(leaf(threads, 'search <inboxId>', 'Search threads (across Inbox, Sent and Archive unless --folder is spam or trash)')),
    ({ client, opts, args: [id] }) => client.inboxes.threads.search(id, threadQuery(opts)));

  act(leaf(threads, 'get <inboxId> <threadId>', 'Retrieve a thread'), ({ client, args: [id, threadId] }) =>
    client.inboxes.threads.get(id, threadId),
  );

  act(
    leaf(threads, 'update <inboxId> <threadId>', 'File, mark read/unread or assign a thread')
      .option('--folder <folder>', 'inbox | archive | spam | trash')
      .option('--read', 'mark it read')
      .option('--unread', 'mark it unread')
      .option('--assignee <email>', "a teammate's address")
      .option('--unassign', 'remove the assignee'),
    ({ client, opts, args: [id, threadId] }) => {
      if (opts.read && opts.unread) throw new CliError('Provide only one of --read or --unread.');
      if (opts.assignee && opts.unassign) throw new CliError('Provide only one of --assignee or --unassign.');
      return client.inboxes.threads.update(id, threadId, clean({
        folder: opts.folder,
        read: opts.read ? true : undefined,
        unread: opts.unread ? true : undefined,
        assignee: opts.unassign ? null : opts.assignee,
      }));
    },
  );

  act(
    leaf(threads, 'delete <inboxId> <threadId>', 'Move a thread to Trash (one already in Trash is removed for good)'),
    ({ client, args: [id, threadId] }) => client.inboxes.threads.remove(id, threadId),
  );

  act(
    leaf(threads, 'add-labels <inboxId> <threadId>', 'Add labels to a thread')
      .requiredOption('--labels <labelId>', 'label ids (repeatable or comma-separated)', collect),
    ({ client, opts, args: [id, threadId] }) => client.inboxes.threads.addLabels(id, threadId, { labels: opts.labels }),
  );

  act(
    leaf(threads, 'set-labels <inboxId> <threadId>', "Make these the thread's only labels (--clear removes all)")
      .option('--labels <labelId>', 'label ids (repeatable or comma-separated)', collect)
      .option('--clear', 'remove every label'),
    ({ client, opts, args: [id, threadId] }) => {
      if (opts.labels && opts.clear) throw new CliError('Provide only one of --labels or --clear.');
      if (!opts.labels && !opts.clear) throw new CliError('Provide --labels or --clear.');
      return client.inboxes.threads.setLabels(id, threadId, { labels: opts.clear ? [] : opts.labels });
    },
  );

  act(
    leaf(threads, 'remove-label <inboxId> <threadId> <labelId>', 'Take one label off a thread'),
    ({ client, args: [id, threadId, labelId] }) => client.inboxes.threads.removeLabel(id, threadId, labelId),
  );

  act(
    leaf(threads, 'emails <inboxId> <threadId>', "One page of a thread's messages, oldest first")
      .option('--limit <n>', 'messages per page (1-100, default 100) — keep paging while has_more is true')
      .option('--after <emailId>', 'the last email id of the previous page'),
    ({ client, opts, args: [id, threadId] }) => {
      const page = clean({ limit: toInt(opts.limit, '--limit'), after: opts.after });
      // No params at all without the flags, so the call is what it was before.
      return client.inboxes.threads.listEmails(id, threadId, ...(Object.keys(page).length ? [page] : []));
    },
  );

  act(
    leaf(threads, 'email <inboxId> <threadId> <emailId>', 'Retrieve one message of a thread'),
    ({ client, args: [id, threadId, emailId] }) => client.inboxes.threads.getEmail(id, threadId, emailId),
  );

  act(
    withMessageFlags(leaf(threads, 'reply <inboxId> <threadId> <emailId>', 'Reply from the inbox address (to the sender unless --to is given)'))
      .option('--to <address>', 'recipients (repeatable or comma-separated)', collect)
      .option('--reply-all', 'reply to everyone on the message')
      .option('--attachment <path>', ATTACHMENT_HELP.withUrl, append)
      .option('--attachment-url <url>', ATTACHMENT_URL_HELP, append)
      .option('--idempotency-key <key>', IDEMPOTENCY_KEY_HELP),
    ({ client, opts, args: [id, threadId, emailId] }) => {
      const body = clean({ ...messageBody(opts), reply_all: opts.replyAll, attachments: readAttachments(opts) });
      return client.inboxes.threads.reply(id, threadId, emailId, body,
        opts.idempotencyKey ? { idempotencyKey: opts.idempotencyKey } : undefined);
    },
  );

  act(
    withMessageFlags(leaf(threads, 'forward <inboxId> <threadId> <emailId>', 'Forward a message (its received files are attached)'))
      .requiredOption('--to <address>', 'recipients (repeatable or comma-separated)', collect)
      .option('--attachment <path>', ATTACHMENT_HELP.withUrl, append)
      .option('--attachment-url <url>', ATTACHMENT_URL_HELP, append)
      .option('--idempotency-key <key>', IDEMPOTENCY_KEY_HELP),
    ({ client, opts, args: [id, threadId, emailId] }) =>
      client.inboxes.threads.forward(id, threadId, emailId, clean({ ...messageBody(opts), attachments: readAttachments(opts) }),
        opts.idempotencyKey ? { idempotencyKey: opts.idempotencyKey } : undefined),
  );

  // ---- drafts ----
  const drafts = inboxes.command('drafts').description("Manage an inbox's unsent messages");

  act(
    withMessageFlags(leaf(drafts, 'create <inboxId>', 'Start a draft (compose, or an answer to --email-id)'))
      .option('--to <address>', 'recipients (repeatable or comma-separated)', collect)
      .option('--mode <mode>', 'compose (default) | reply | reply_all | forward')
      .option('--email-id <id>', 'the thread email being answered (not for compose)')
      // Draft attachments take inline content only (the API refuses `path`).
      .option('--attachment <path>', ATTACHMENT_HELP.inlineOnly, append),
    ({ client, opts, args: [id] }) =>
      client.inboxes.drafts.create(id, clean({
        mode: opts.mode, email_id: opts.emailId, ...messageBody(opts), attachments: readAttachments(opts, 'inlineOnly'),
      })),
  );

  act(withPagination(leaf(drafts, 'list <inboxId>', 'Unsent messages, most recently edited first')), ({ client, opts, args: [id] }) =>
    client.inboxes.drafts.list(id, pagination(opts)),
  );

  act(leaf(drafts, 'get <inboxId> <draftId>', 'Retrieve a draft'), ({ client, args: [id, draftId] }) =>
    client.inboxes.drafts.get(id, draftId),
  );

  act(
    withMessageFlags(leaf(drafts, 'update <inboxId> <draftId>', 'Change any of to, cc, bcc, subject, html, text'))
      .option('--to <address>', 'recipients (repeatable or comma-separated)', collect),
    ({ client, opts, args: [id, draftId] }) => {
      const body = clean(messageBody(opts));
      if (!Object.keys(body).length) throw new CliError('Provide at least one of --to, --cc, --bcc, --subject, --html or --text.');
      return client.inboxes.drafts.update(id, draftId, body);
    },
  );

  act(leaf(drafts, 'delete <inboxId> <draftId>', 'Discard a draft'), ({ client, args: [id, draftId] }) =>
    client.inboxes.drafts.remove(id, draftId),
  );

  act(
    leaf(drafts, 'send <inboxId> <draftId>', 'Send a draft from the inbox address and remove it')
      .option('--idempotency-key <key>', IDEMPOTENCY_KEY_HELP),
    ({ client, opts, args: [id, draftId] }) =>
      client.inboxes.drafts.send(id, draftId, opts.idempotencyKey ? { idempotencyKey: opts.idempotencyKey } : undefined),
  );

  // ---- agent ----
  const agent = inboxes.command('agent').description("An inbox's AI agent settings (settings only; it never acts on its own)");

  act(leaf(agent, 'get <inboxId>', 'Retrieve the agent settings'), ({ client, args: [id] }) =>
    client.inboxes.agent.get(id),
  );

  act(
    leaf(agent, 'update <inboxId>', 'Change any part of the agent settings; the rest is kept')
      .option('--instructions <text>', 'instructions (up to 4,000 characters)')
      .option('--actions <action>', 'draft_reply, apply_label, assign, archive, mark_spam, forward (repeatable or comma-separated)', collect)
      .option('--tone <json>', 'tone as JSON, e.g. \'{"length":30,"register":20}\' (0-100 each)'),
    ({ client, opts, args: [id] }) => {
      const body = clean({ instructions: opts.instructions, actions: opts.actions, tone: parseJson(opts.tone, '--tone') });
      if (!Object.keys(body).length) throw new CliError('Provide --instructions, --actions or --tone.');
      return client.inboxes.agent.update(id, body);
    },
  );
}

module.exports = { register };

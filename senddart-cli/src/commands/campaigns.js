'use strict';

const { collect, parseJson, clean, toInt, withPagination, pagination } = require('../helpers');

/** Same rule and help text as `emails send --idempotency-key` (1-255 characters, server-validated). */
const IDEMPOTENCY_KEY_HELP = 'idempotency key for safe retries (1-255 characters)';

/**
 * The SDK request options for `--idempotency-key`, as trailing arguments: none
 * at all when the flag is absent, so the call is exactly what it was before.
 */
function keyed(opts) {
  return opts.idempotencyKey ? [{ idempotencyKey: opts.idempotencyKey }] : [];
}

/** Flags shared by `campaigns followup-create` and `campaigns followup-update`. */
function withFollowupFlags(cmd) {
  return cmd
    .requiredOption('--condition <condition>', "who gets it: 'delivered' | 'opened' | 'clicked' | 'replied'")
    .requiredOption('--delay-days <n>', 'whole days to wait after the condition is met (0-7)')
    .requiredOption('--delay-hours <n>', 'extra hours to wait (0-23)')
    .requiredOption('--html <html>', 'follow-up HTML body')
    .option('--subject <subject>', "subject line (default: the campaign's subject)")
    .option('--auto-followup', 'keep sending to recipients who meet the condition later on');
}

/** Map the follow-up flags onto the API body. */
function followupBody(opts) {
  return clean({
    condition: opts.condition,
    delay_days: toInt(opts.delayDays, '--delay-days'),
    delay_hours: toInt(opts.delayHours, '--delay-hours'),
    html: opts.html,
    subject: opts.subject,
    auto_followup: opts.autoFollowup,
  });
}

/** Flags shared by `campaigns create` and `campaigns update`. */
function withCampaignBodyFlags(cmd) {
  return cmd
    .option('--reply-to <address>', 'reply-to address (repeatable or comma-separated)', collect)
    .option('--preview-text <text>', 'inbox preview text (max 150 characters)')
    .option('--schedule-timezone <tz>', "IANA timezone the schedule + daily batching are evaluated in, e.g. 'America/New_York'")
    .option('--daily-batch-size <n>', 'max recipients fanned out per batch-day (1-100000)')
    .option('--unsubscribe-policy <policy>', "'account' (default) | 'domain' | 'ignore'")
    .option('--list-to', 'show a generated mailing-list address as the visible To')
    .option('--recurrence <interval>', "'daily' | 'weekly' | 'monthly'")
    .option('--recurrence-every <n>', 'periods between recurring sends (1-365, default 1)')
    .option('--ab-test <json>', 'A/B config as JSON, e.g. \'{"enabled":true,"subject_b":"B"}\'')
    .option('--followups <json>', 'follow-ups as a JSON array (max 5) of {condition,delay,html,subject?}');
}

/** Map the shared body flags onto the API field names. */
function campaignBody(opts) {
  return {
    reply_to: opts.replyTo,
    preview_text: opts.previewText,
    schedule_timezone: opts.scheduleTimezone,
    daily_batch_size: toInt(opts.dailyBatchSize, '--daily-batch-size'),
    unsubscribe_policy: opts.unsubscribePolicy,
    list_to: opts.listTo,
    recurrence: opts.recurrence,
    recurrence_every: toInt(opts.recurrenceEvery, '--recurrence-every'),
    ab_test: parseJson(opts.abTest, '--ab-test'),
    followups: parseJson(opts.followups, '--followups'),
  };
}

function register({ group, leaf, act }) {
  const campaigns = group('campaigns', "Manage campaigns (bulk sends to a domain's contact pool)");

  act(
    withCampaignBodyFlags(
      leaf(campaigns, 'create', 'Create a draft campaign')
        .requiredOption('--domain <domain>', 'the sending domain whose contact pool this campaign targets')
        .requiredOption('--from <from>', "sender, e.g. 'Acme <hi@yourdomain.com>'")
        .requiredOption('--subject <subject>', 'subject line')
        .option('--html <html>', 'HTML body')
        .option('--text <text>', 'plain-text body')
        .option('--name <name>', 'internal campaign name')
        .option('--segment-id <id>', 'target a segment instead of the whole pool')
        .option('--topic-id <id>', 'gate recipients by a topic subscription'),
    )
      .option('--send', 'send (or schedule) the campaign immediately on create')
      .option('--scheduled-at <when>', "with --send: ISO 8601 or a phrase like 'in 1 min' (max 30 days ahead)")
      .option('--idempotency-key <key>', IDEMPOTENCY_KEY_HELP),
    ({ client, opts }) =>
      client.campaigns.create(
        clean({
          domain: opts.domain,
          from: opts.from,
          subject: opts.subject,
          html: opts.html,
          text: opts.text,
          name: opts.name,
          segment_id: opts.segmentId,
          topic_id: opts.topicId,
          send: opts.send,
          scheduled_at: opts.scheduledAt,
          ...campaignBody(opts),
        }),
        ...keyed(opts),
      ),
  );

  act(
    leaf(campaigns, 'send <id>', 'Send a campaign now, schedule it, or send its next manual batch')
      .option('--scheduled-at <when>', "ISO 8601 timestamp, or a phrase like 'in 1 min' (in the future, max 30 days ahead)")
      .option('--schedule-timezone <tz>', 'IANA timezone daily batching evaluates batch-days in')
      .option('--recipient-limit <n>', 'send a manual batch: only the next <n> recipients not attempted yet (1-100000)')
      .option('--idempotency-key <key>', IDEMPOTENCY_KEY_HELP),
    ({ client, opts, args: [id] }) => {
      const payload = clean({
        scheduled_at: opts.scheduledAt,
        schedule_timezone: opts.scheduleTimezone,
        recipient_limit: toInt(opts.recipientLimit, '--recipient-limit'),
      });
      return client.campaigns.send(id, Object.keys(payload).length ? payload : undefined, ...keyed(opts));
    },
  );

  act(leaf(campaigns, 'get <id>', 'Retrieve a campaign'), ({ client, args: [id] }) =>
    client.campaigns.get(id),
  );

  act(withPagination(leaf(campaigns, 'list', 'List campaigns')), ({ client, opts }) =>
    client.campaigns.list(pagination(opts)),
  );

  act(
    withCampaignBodyFlags(
      leaf(campaigns, 'update <id>', 'Update a draft campaign (a --name-only rename works in any status)')
        .option('--domain <domain>', 're-target another sending domain (clears segment and topic)')
        .option('--from <from>', 'sender')
        .option('--subject <subject>', 'subject line')
        .option('--html <html>', 'HTML body')
        .option('--text <text>', 'plain-text body')
        .option('--name <name>', 'internal campaign name')
        .option('--segment-id <id>', 're-target a segment')
        .option('--topic-id <id>', 're-target a topic gate'),
    ),
    ({ client, opts, args: [id] }) =>
      client.campaigns.update(
        id,
        clean({
          domain: opts.domain,
          from: opts.from,
          subject: opts.subject,
          html: opts.html,
          text: opts.text,
          name: opts.name,
          segment_id: opts.segmentId,
          topic_id: opts.topicId,
          ...campaignBody(opts),
        }),
      ),
  );

  act(
    leaf(
      campaigns,
      'cancel <id>',
      'Stop a campaign (back to draft, or terminal canceled if it is already queued)',
    ),
    ({ client, args: [id] }) => client.campaigns.cancel(id),
  );

  act(leaf(campaigns, 'stats <id>', 'Per-campaign analytics'), ({ client, args: [id] }) =>
    client.campaigns.stats(id),
  );

  act(
    leaf(
      campaigns,
      'engagement <id>',
      'Who opened, clicked and replied (not paginated; each list is capped at 500 rows)',
    ),
    ({ client, args: [id] }) => client.campaigns.engagement(id),
  );

  act(
    leaf(campaigns, 'ab <id>', 'A/B winner evaluation for an A/B campaign'),
    ({ client, args: [id] }) => client.campaigns.ab(id),
  );

  act(leaf(campaigns, 'duplicate <id>', 'Copy a campaign (any status) into a new draft'), ({ client, args: [id] }) =>
    client.campaigns.duplicate(id),
  );

  act(
    leaf(campaigns, 'test <id>', "Send the campaign's saved content as one [Test] email to up to 5 addresses")
      .requiredOption('--to <address>', 'recipient (repeatable or comma-separated; max 5)', collect)
      .option('--idempotency-key <key>', IDEMPOTENCY_KEY_HELP),
    ({ client, opts, args: [id] }) =>
      client.campaigns.test(
        id,
        { to: opts.to },
        opts.idempotencyKey ? { idempotencyKey: opts.idempotencyKey } : undefined,
      ),
  );

  act(
    leaf(campaigns, 'save-template <id>', "Save a campaign's content as a new draft template"),
    ({ client, args: [id] }) => client.campaigns.saveAsTemplate(id),
  );

  act(
    leaf(campaigns, 'continue <id>', 'Resume a paused campaign once the server checks pass')
      .option('--idempotency-key <key>', IDEMPOTENCY_KEY_HELP),
    ({ client, opts, args: [id] }) => client.campaigns.continueSending(id, ...keyed(opts)),
  );

  act(
    leaf(campaigns, 'bounced-contacts <id>', 'Audience contacts that bounced on this campaign (count, sample, version)'),
    ({ client, args: [id] }) => client.campaigns.bouncedContacts(id),
  );

  act(
    // `version` is positional: `--version` is the program's own flag.
    leaf(
      campaigns,
      'remove-bounced-contacts <id> <version>',
      "Delete the bounced contacts from the campaign's audience (<version> = the one `campaigns bounced-contacts` printed)",
      { confirm: ({ args: [id] }) => `This would delete every contact that bounced on campaign ${id} from its audience.` },
    ),
    ({ client, args: [id, version] }) => client.campaigns.removeBouncedContacts(id, { version }),
  );

  act(leaf(campaigns, 'batches <id>', 'Daily-batch send progress'), ({ client, args: [id] }) =>
    client.campaigns.batches(id),
  );

  act(
    withFollowupFlags(leaf(campaigns, 'followup-create <id>', 'Add a follow-up to a sending or sent campaign (max 5 active)'))
      .option('--idempotency-key <key>', IDEMPOTENCY_KEY_HELP),
    ({ client, opts, args: [id] }) => client.campaigns.createFollowup(id, followupBody(opts), ...keyed(opts)),
  );

  act(
    leaf(campaigns, 'followup-get <id> <followupId>', 'Retrieve a follow-up and its delivery counts'),
    ({ client, args: [id, followupId] }) => client.campaigns.getFollowup(id, followupId),
  );

  act(
    withFollowupFlags(leaf(campaigns, 'followup-update <id> <followupId>', "Replace a follow-up's settings (send every flag again)"))
      .option('--resend-previously-sent', 'also send the new content to recipients who already got it'),
    ({ client, opts, args: [id, followupId] }) =>
      client.campaigns.updateFollowup(id, followupId, clean({
        ...followupBody(opts),
        resend_previously_sent: opts.resendPreviouslySent,
      })),
  );

  act(
    leaf(campaigns, 'followup-cancel <id> <followupId>', 'Cancel a follow-up (pending deliveries stop)'),
    ({ client, args: [id, followupId] }) => client.campaigns.removeFollowup(id, followupId),
  );

  // Takes no --idempotency-key: the API does not de-duplicate this call.
  act(
    leaf(campaigns, 'followup-retry <id> <followupId>', 'Send a failed follow-up again to the recipients it has not reached'),
    ({ client, args: [id, followupId] }) => client.campaigns.retryFollowup(id, followupId),
  );

  act(
    leaf(campaigns, 'recipients <id>', 'One page of the people a campaign went to (page with --after = the last row id)')
      .option('--type <type>', 'only one outcome: delivered | opened | clicked | bounced | complained | failed | suppressed')
      .option('--limit <n>', 'rows per page (1-100, default 20)')
      .option('--after <id>', 'the id of the last recipient on the previous page'),
    ({ client, opts, args: [id] }) =>
      client.campaigns.recipients(id, clean({ type: opts.type, limit: toInt(opts.limit, '--limit'), after: opts.after })),
  );

  act(
    leaf(campaigns, 'clicked-links <id>', 'Every tracked link with its click total, most-clicked first')
      .option('--limit <n>', 'how many links (1-100, default 50)'),
    ({ client, opts, args: [id] }) =>
      client.campaigns.clickedLinks(id, clean({ limit: toInt(opts.limit, '--limit') })),
  );

  act(leaf(campaigns, 'delete <id>', 'Delete a campaign'), ({ client, args: [id] }) =>
    client.campaigns.remove(id),
  );
}


module.exports = { register };

'use strict';

const { CliError, parseJson, clean, toInt, withPagination, pagination } = require('../helpers');

function register({ group, leaf, act }) {
  const segments = group('segments', 'Manage contact segments (scoped to a sending domain)');

  act(
    leaf(segments, 'create', 'Create a segment on a sending domain')
      .requiredOption('--domain <domain>', 'the sending domain this segment belongs to')
      .requiredOption('--name <name>', 'segment name (unique within the domain)')
      .option('--filter <json>', "filter as JSON, e.g. '{\"status\":\"subscribed\"}'"),
    ({ client, opts }) =>
      client.segments.create(
        clean({ domain: opts.domain, name: opts.name, filter: parseJson(opts.filter, '--filter') }),
      ),
  );

  act(
    withPagination(
      leaf(segments, 'list', "List a domain's segments").requiredOption(
        '--domain <domain>',
        'the sending domain whose segments to list',
      ),
    ),
    ({ client, opts }) => client.segments.list({ domain: opts.domain, ...pagination(opts) }),
  );

  act(leaf(segments, 'get <id>', 'Retrieve a segment'), ({ client, args: [id] }) =>
    client.segments.get(id),
  );

  act(
    withPagination(leaf(segments, 'contacts <id>', 'Preview the contacts a segment currently resolves to')),
    ({ client, opts, args: [id] }) => client.segments.contacts(id, pagination(opts)),
  );

  act(
    leaf(segments, 'update <id>', 'Update a segment')
      .option('--name <name>', 'new name')
      .option('--filter <json>', 'new filter as JSON'),
    ({ client, opts, args: [id] }) =>
      client.segments.update(id, clean({ name: opts.name, filter: parseJson(opts.filter, '--filter') })),
  );

  act(
    leaf(segments, 'move <id>', 'Move one contact (--contact-id) or all (--all) to another segment of the same audience', {
      // Only the bulk move needs --yes: one contact is easily moved back, and --preview moves nothing.
      confirm: ({ opts, args: [id] }) =>
        opts.all && !opts.contactId && !opts.preview
          ? `This would move every contact in segment ${id} to segment ${opts.destinationId}.`
          : null,
    })
      .requiredOption('--destination-id <id>', 'the segment to move contacts into')
      .option('--contact-id <id>', 'move this one contact')
      .option('--all', 'move every contact in the segment')
      .option('--preview', 'count and check only; nothing moves')
      .option('--expected-count <n>', 'fail (409) unless the source still holds exactly this many contacts'),
    ({ client, opts, args: [id] }) => {
      if (!!opts.contactId === !!opts.all) throw new CliError('Pass exactly one of --contact-id or --all.');
      return client.segments.move(id, clean({
        destination_id: opts.destinationId,
        contact_id: opts.contactId,
        all: opts.all,
        preview: opts.preview,
        expected_count: toInt(opts.expectedCount, '--expected-count'),
      }));
    },
  );

  act(leaf(segments, 'delete <id>', 'Delete a segment'), ({ client, args: [id] }) =>
    client.segments.remove(id),
  );
}

module.exports = { register };

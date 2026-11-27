'use strict';

const fs = require('node:fs');
const { CliError, collect, clean, withPagination, pagination } = require('../helpers');

/** Addresses from --emails and/or one-per-line (or comma-separated) --file. */
function addresses(opts) {
  let out = opts.emails || [];
  if (opts.file) {
    let text;
    try { text = fs.readFileSync(opts.file, 'utf8'); }
    catch (err) { throw new CliError(`Cannot read --file ${opts.file}: ${err.message}`); }
    out = out.concat(text.split(/[\s,;]+/).map((s) => s.trim()).filter(Boolean));
  }
  return out;
}

// The suppression list: addresses SendDart will not send to.
function register({ group, leaf, act }) {
  const suppressions = group('suppressions', 'Manage the suppression list (addresses SendDart will not send to)');

  act(
    leaf(suppressions, 'add <email>', 'Add one address (already listed: the existing row is returned)'),
    ({ client, args: [email] }) => client.suppressions.create({ email }),
  );

  act(
    withPagination(leaf(suppressions, 'list', 'List suppressions, newest first'))
      .option('--origin <origin>', "'bounce' | 'complaint' | 'manual' | 'unsubscribe'")
      .option('--search <text>', 'match part of the address')
      .option('--created-after <iso>', 'added at or after this ISO 8601 date-time')
      .option('--created-before <iso>', 'added before this ISO 8601 date-time'),
    ({ client, opts }) =>
      client.suppressions.list(clean({
        ...pagination(opts),
        origin: opts.origin,
        search: opts.search,
        created_after: opts.createdAfter,
        created_before: opts.createdBefore,
      })),
  );

  act(leaf(suppressions, 'get <idOrEmail>', 'Retrieve a suppression by its id or address'), ({ client, args: [ref] }) =>
    client.suppressions.get(ref),
  );

  act(
    leaf(suppressions, 'delete <idOrEmail>', 'Remove a suppression (by address: every row for it)', {
      confirm: ({ args: [ref] }) => `This would remove ${ref} from the suppression list, so it can be sent to again.`,
    }),
    ({ client, args: [ref] }) => client.suppressions.remove(ref),
  );

  act(
    leaf(suppressions, 'batch-add', 'Add up to 1,000 addresses (skipped ones are listed with a reason)')
      .option('--emails <address>', 'addresses (repeatable or comma-separated)', collect)
      .option('--file <path>', 'a file of addresses, one per line'),
    ({ client, opts }) => {
      const emails = addresses(opts);
      if (!emails.length) throw new CliError('Provide --emails or --file.');
      return client.suppressions.batchAdd({ emails });
    },
  );

  act(
    leaf(suppressions, 'batch-remove', 'Remove up to 1,000 suppressions by id and/or address')
      .option('--ids <id>', 'suppression ids (repeatable or comma-separated)', collect)
      .option('--emails <address>', 'addresses (repeatable or comma-separated)', collect)
      .option('--file <path>', 'a file of addresses, one per line'),
    ({ client, opts }) => {
      const emails = addresses(opts);
      if (!emails.length && !opts.ids) throw new CliError('Provide --ids, --emails or --file.');
      return client.suppressions.batchRemove(clean({ ids: opts.ids, emails: emails.length ? emails : undefined }));
    },
  );
}

module.exports = { register };

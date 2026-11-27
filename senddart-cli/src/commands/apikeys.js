'use strict';

const { CliError, collect, clean, withPagination, pagination } = require('../helpers');

// Listing needs read access. create / update / delete need a FULL-ACCESS key
// (or the dashboard): a sending-only key gets 401 restricted_api_key, so a
// leaked sending key cannot mint itself a wider one.
function register({ group, leaf, act }) {
  const apiKeys = group('api-keys', 'Manage API keys (create/update/delete need a full-access key)');

  act(
    leaf(apiKeys, 'create', 'Create an API key (the full secret `token` is shown once)')
      .requiredOption('--name <name>', 'key name (max 50 characters)')
      .option('--permission <permission>', "'full_access' (default) | 'sending_access'")
      .option('--domain-id <id>', 'restrict a sending_access key to this domain (repeatable or comma-separated)', collect),
    ({ client, opts }) =>
      client.apiKeys.create(clean({ name: opts.name, permission: opts.permission, domain_ids: opts.domainId })),
  );

  act(withPagination(leaf(apiKeys, 'list', 'List API keys')), ({ client, opts }) =>
    client.apiKeys.list(pagination(opts)),
  );

  act(
    leaf(apiKeys, 'update <id>', "Rename a key or change its permission or domain restriction (the secret never changes)")
      .option('--name <name>', 'new name')
      .option('--permission <permission>', "'full_access' (clears a restriction) | 'sending_access'")
      .option('--domain-id <id>', 'restrict to these domains (repeatable or comma-separated)', collect)
      .option('--all-domains', 'remove the domain restriction'),
    ({ client, opts, args: [id] }) => {
      if (opts.domainId && opts.allDomains) throw new CliError('Provide only one of --domain-id or --all-domains.');
      const body = clean({
        name: opts.name,
        permission: opts.permission,
        domain_ids: opts.allDomains ? null : opts.domainId,
      });
      if (!Object.keys(body).length) throw new CliError('Provide --name, --permission, --domain-id or --all-domains.');
      return client.apiKeys.update(id, body);
    },
  );

  act(
    leaf(apiKeys, 'delete <id>', 'Revoke an API key (it stops working at once)', {
      confirm: ({ args: [id] }) => `This would revoke API key ${id}; it stops working at once.`,
    }),
    ({ client, args: [id] }) => client.apiKeys.remove(id),
  );
}

module.exports = { register };

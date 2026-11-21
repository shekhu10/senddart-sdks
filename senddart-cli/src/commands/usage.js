'use strict';

// GET /usage — the account's meters and limits.
function register({ group, leaf, act }) {
  const usage = group('usage', "Show the account's usage meters and limits");

  act(leaf(usage, 'get', 'Usage meters and limits (limit null = unlimited)'), ({ client }) =>
    client.usage.get(),
  );
}

module.exports = { register };

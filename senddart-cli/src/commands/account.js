'use strict';

// GET /user — the account the API key belongs to.
function register({ group, leaf, act }) {
  const account = group('account', 'Show the account this API key belongs to');

  act(leaf(account, 'get', "Plan, status and timezone of the key's account"), ({ client }) =>
    client.account.get(),
  );
}

module.exports = { register };

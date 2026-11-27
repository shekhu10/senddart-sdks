'use strict';

// GET /reputation — the account's and each sending domain's sending capacity.
function register({ group, leaf, act }) {
  const reputation = group('reputation', "Show the account's and each domain's sending capacity");

  act(leaf(reputation, 'get', 'Warm-up stage, throttles and hourly/daily windows, and what lifts the limit (limit null = no limit)'), ({ client }) =>
    client.reputation.get(),
  );
}

module.exports = { register };

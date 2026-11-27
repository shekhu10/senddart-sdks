#!/usr/bin/env node
'use strict';

const { main } = require('../src/cli');

main(process.argv.slice(2)).then(
  (code) => {
    process.exitCode = code;
  },
  (err) => {
    // run() reports every failure itself, so this is a last resort — and it
    // still keeps the contract: a JSON error object on stderr, exit 1.
    const error = { statusCode: null, name: 'unexpected_error', message: String(err && err.message ? err.message : err) };
    process.stderr.write(`${JSON.stringify(error, null, 2)}\n`);
    process.exitCode = 1;
  },
);

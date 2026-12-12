'use strict';

const { Command } = require('commander');
const { CliError } = require('./helpers');

const VERSION = require('../package.json').version;

const RESOURCES = [
  require('./commands/emails'),
  require('./commands/domains'),
  require('./commands/contacts'),
  require('./commands/contact_properties'),
  require('./commands/audiences'),
  require('./commands/segments'),
  require('./commands/topics'),
  require('./commands/campaigns'),
  require('./commands/templates'),
  require('./commands/automations'),
  require('./commands/webhooks'),
  require('./commands/apikeys'),
  require('./commands/events'),
  require('./commands/logs'),
  require('./commands/polls'),
  require('./commands/account'),
  require('./commands/inboxes'),
  require('./commands/suppressions'),
  require('./commands/usage'),
  require('./commands/reputation'),
];

/**
 * Build the execution context. Everything side-effectful (client construction,
 * writing, environment) is injectable so tests can run the command layer with
 * a mocked SDK client.
 */
function createContext(overrides = {}) {
  return {
    createClient(apiKey, options) {
      const { SendDart } = require('senddart');
      return new SendDart(apiKey, options);
    },
    // Pure, offline signature check. The SDK exports it as a standalone
    // function precisely so it can be used WITHOUT a client — `webhooks verify`
    // makes no HTTP request, so it must not demand an API key it never sends.
    verifyWebhook(payload, headers, secret, options) {
      const { verifyWebhookSignature } = require('senddart');
      return verifyWebhookSignature(payload, headers, secret, options);
    },
    stdout: (s) => process.stdout.write(s),
    stderr: (s) => process.stderr.write(s),
    env: process.env,
    exitCode: 0,
    ...overrides,
  };
}

/**
 * The request timeout from --timeout, else SENDDART_TIMEOUT_MS: whole
 * milliseconds, 0 to disable. `undefined` (neither set) leaves the SDK's 30s
 * default. The SDK still waits at least its own floor on long-running routes.
 */
function resolveTimeout(ctx, opts) {
  const fromFlag = opts.timeout !== undefined;
  const raw = fromFlag ? opts.timeout : ctx.env.SENDDART_TIMEOUT_MS;
  if (raw === undefined || raw === '') return undefined;
  const ms = Number(raw);
  if (String(raw).trim() === '' || !Number.isInteger(ms) || ms < 0) {
    throw new CliError(
      `${fromFlag ? '--timeout' : 'SENDDART_TIMEOUT_MS'} must be a whole number of milliseconds, 0 or greater (0 disables the timeout), got: ${raw}`,
    );
  }
  return ms;
}

/** Resolve auth/base-url/timeout flags (falling back to env) into an SDK client. */
function getClient(ctx, opts) {
  const locale = opts.locale || ctx.env.SENDDART_LOCALE;
  const apiKey = opts.apiKey || ctx.env.SENDDART_API_KEY;
  if (!apiKey) {
    const messages = require('./missing_key.json');
    const tag = (locale || 'en').toLowerCase();
    const text = Object.hasOwn(messages, tag) ? messages[tag] : messages[tag.split('-')[0]];
    throw new CliError(typeof text === 'string' ? text : messages.en);
  }
  const options = {};
  if (locale) options.locale = locale;
  const baseUrl = opts.baseUrl || ctx.env.SENDDART_BASE_URL;
  if (baseUrl) options.baseUrl = baseUrl;
  const timeoutMs = resolveTimeout(ctx, opts);
  if (timeoutMs !== undefined) options.timeoutMs = timeoutMs;
  return ctx.createClient(apiKey, options);
}

/** Print a success payload: pretty JSON by default, raw compact with --json. */
function print(ctx, data, opts) {
  const s = opts.json ? JSON.stringify(data) : JSON.stringify(data, null, 2);
  ctx.stdout(`${s}\n`);
}

/**
 * Print an API/CLI error to stderr and mark the run failed. `--json` means
 * "raw compact JSON output" for BOTH streams — an error printed pretty while
 * the flag asked for compact made the flag a half-truth.
 */
function fail(ctx, error, opts = {}) {
  ctx.stderr(`${opts.json ? JSON.stringify(error) : JSON.stringify(error, null, 2)}\n`);
  ctx.exitCode = 1;
}

/**
 * The error object for a failure that is neither an API answer nor a rejected
 * flag: a fault inside the CLI or the SDK (a file that cannot be written, a
 * bug). It is reported like every other failure, never as a bare message.
 */
function unexpected(err) {
  return { statusCode: null, name: 'unexpected_error', message: String(err && err.message ? err.message : err) };
}

/**
 * Build the toolkit passed to each resource module: `group` creates a
 * top-level resource command, `leaf` a subcommand carrying the shared
 * auth/output flags, and `act` wires a handler that receives the SDK client
 * and returns its `{ data, error }` result.
 */
function makeToolkit(program, ctx) {
  // Commands declared `local` make no HTTP request, so they neither resolve a
  // client nor advertise the auth flags. Declared once, on the leaf; `act` reads
  // it back rather than taking a second, drift-prone copy of the same fact.
  const localCommands = new WeakSet();
  // Commands declared with `confirm` remove or move data for good. `confirm`
  // returns a sentence saying what this run would do (or null when this run is
  // harmless, e.g. a --preview); without --yes, `act` reports that sentence as
  // a `confirmation_required` error and sends nothing.
  const destructive = new WeakMap();

  function group(name, description) {
    return program.command(name).description(description);
  }
  function leaf(parent, spec, description, options = {}) {
    const cmd = parent.command(spec).description(description);
    if (options.local) {
      localCommands.add(cmd);
    } else {
      cmd
        .option('--api-key <key>', 'API key (default: SENDDART_API_KEY env var)')
        .option('--locale <tag>', 'response language (default: SENDDART_LOCALE)')
        .option('--base-url <url>', 'API base URL (default: SENDDART_BASE_URL env var)')
        .option('--timeout <ms>', 'request timeout in milliseconds (default: SENDDART_TIMEOUT_MS env var, else 30000; 0 disables)');
    }
    if (options.confirm) {
      destructive.set(cmd, options.confirm);
      cmd.option('--yes', 'confirm this destructive action (without it nothing is changed)');
    }
    // `--json` still applies: a local command prints its result like any other.
    return cmd.option('--json', 'raw compact JSON output (default: pretty-printed)');
  }
  function act(cmd, handler) {
    cmd.action(async (...cbArgs) => {
      const command = cbArgs[cbArgs.length - 1];
      const args = cbArgs.slice(0, -1);
      const opts = command.opts();
      try {
        const confirm = destructive.get(cmd);
        const pending = confirm && !opts.yes ? confirm({ opts, args }) : null;
        if (pending) {
          return fail(ctx, {
            statusCode: null,
            name: 'confirmation_required',
            message: `${pending} Nothing was changed. Re-run with --yes to confirm.`,
          }, opts);
        }
        const client = localCommands.has(cmd) ? undefined : getClient(ctx, opts);
        const result = await handler({ client, ctx, opts, args });
        if (result && result.error) return fail(ctx, result.error, opts);
        print(ctx, result ? result.data : null, opts);
        // A handler can flag a 200 body that reports a failed operation with
        // `failed` (an older API's POST /webhooks/:id/test → { ok: false }) so
        // the body is still printed but the shell sees 1.
        if (result && result.failed) ctx.exitCode = 1;
        return undefined;
      } catch (err) {
        if (err instanceof CliError) {
          return fail(ctx, { statusCode: null, name: 'cli_error', message: err.message }, opts);
        }
        return fail(ctx, unexpected(err), opts);
      }
    });
    return cmd;
  }
  return { group, leaf, act };
}

/**
 * Make every command group (the program included) report being run with no
 * command (`senddart emails`, bare `senddart`) as a usage error, like every
 * other failure, instead of commander printing its help to stderr. Commander
 * asks for help with `{ error: true }` only in that case; `--help` and
 * `senddart help` still print help.
 */
function refuseMissingCommand(cmd) {
  if (!cmd.commands.length) return;
  const showHelp = cmd.help.bind(cmd);
  cmd.help = (contextOptions) => {
    if (!contextOptions || !contextOptions.error) return showHelp(contextOptions);
    const path = [];
    for (let c = cmd; c; c = c.parent) path.unshift(c.name());
    throw new CliError(`Missing command. Available: ${cmd.commands.map((c) => c.name()).join(', ')}. `
      + `Run \`${path.join(' ')} --help\` for details.`);
  };
  for (const sub of cmd.commands) refuseMissingCommand(sub);
}

/** Assemble the full commander program for the given context. */
function buildProgram(ctx) {
  const program = new Command();
  program
    .name('senddart')
    .description('Official SendDart CLI — send email, manage domains, contacts, campaigns and more.')
    .version(VERSION)
    .exitOverride()
    .configureOutput({
      writeOut: (s) => ctx.stdout(s),
      writeErr: (s) => ctx.stderr(s),
      // Usage errors are reported by run() as the JSON error object; commander's
      // own plain "error: ..." line would make stderr a mix of the two.
      outputError: () => {},
    })
    .addHelpText(
      'after',
      '\nAuthentication:\n  Set SENDDART_API_KEY (or pass --api-key to any command).\n  Set SENDDART_BASE_URL (or --base-url) to target a different API host.\n  Set SENDDART_TIMEOUT_MS (or --timeout) to change the 30s request timeout.\n\nExamples:\n  senddart emails send --from \'Acme <hi@yourdomain.com>\' --to delivered@test.senddart.com --subject hello --html \'<p>hi</p>\'\n  senddart contacts list --domain yourdomain.com\n  senddart events send --domain yourdomain.com --name signup.completed --email ada@example.com --data \'{"plan":"pro"}\'',
    );

  const toolkit = makeToolkit(program, ctx);
  for (const resource of RESOURCES) resource.register(toolkit);
  refuseMissingCommand(program);
  return program;
}

/**
 * Parse and execute argv (user args only, no node/script prefix).
 * Returns the exit code; never calls process.exit itself.
 */
async function run(ctx, argv) {
  const program = buildProgram(ctx);
  try {
    await program.parseAsync(argv, { from: 'user' });
  } catch (err) {
    // No command has run, so --json is read from argv rather than parsed options.
    const opts = { json: argv.includes('--json') };
    // A command group run with no command (see refuseMissingCommand).
    if (err instanceof CliError) {
      fail(ctx, { statusCode: null, name: 'cli_error', message: err.message }, opts);
      return ctx.exitCode;
    }
    // Commander throws for --help/--version (exitCode 0, text already on
    // stdout) and for usage errors (exitCode 1) because of exitOverride.
    if (err && typeof err.exitCode === 'number' && String(err.code || '').startsWith('commander.')) {
      if (err.exitCode === 0) return ctx.exitCode;
      // Help already printed (only if the process carried a failing exit code
      // into `senddart help`): keep commander's code, add no second output.
      if (err.code === 'commander.help') ctx.exitCode = err.exitCode;
      else fail(ctx, { statusCode: null, name: 'cli_error', message: String(err.message).replace(/^error: /, '').trim() }, opts);
      return ctx.exitCode;
    }
    fail(ctx, unexpected(err), opts);
  }
  return ctx.exitCode;
}

/** Entry point used by bin/senddart.js. */
function main(argv) {
  return run(createContext(), argv);
}

module.exports = { createContext, buildProgram, run, main };

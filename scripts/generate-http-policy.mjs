// Run after editing contracts/http-retry.json. Published SDKs are self-contained.
import { readFileSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const root = new URL('../', import.meta.url);
const { maxWaitSeconds: seconds, preApplicationErrors: errors, keyedPostRoutes: routes, postTimeoutSeconds } = JSON.parse(readFileSync(new URL('contracts/http-retry.json', root), 'utf8'));
if (!Number.isSafeInteger(seconds) || seconds <= 0 || !Array.isArray(errors) || !errors.length ||
    !errors.every(name => /^[a-z_]+$/.test(name)) || new Set(errors).size !== errors.length) {
  throw new Error('Invalid contracts/http-retry.json');
}
if (!Array.isArray(routes) || !routes.length || new Set(routes).size !== routes.length ||
    !routes.every(route => typeof route === 'string' && route.startsWith('/') &&
      route.slice(1).split('/').every(part => part === ':id' || /^[a-z]+$/.test(part)))) {
  throw new Error('Invalid keyed POST routes');
}
const floors = Object.entries(postTimeoutSeconds);
if (!floors.length || !floors.every(([route, seconds]) =>
  /^\/(?:[a-z-]+|:id)(?:\/(?:[a-z-]+|:id))*$/.test(route) && Number.isSafeInteger(seconds) && seconds > 0)) {
  throw new Error('Invalid POST timeout floors');
}
const floorLines = (format) => floors.map(([route, seconds]) =>
  format(route.replaceAll(':id', '[^/]+'), seconds)).join('\n');
const routePattern = '^(?:' + routes.map(route => route.replaceAll(':id', '[^/]+')).join('|') + ')$';
const list = errors.map(name => JSON.stringify(name)).join(', ');
const notice = 'Generated from contracts/http-retry.json by scripts/generate-http-policy.mjs.';
const sources = {
  'senddart-npm/src/http_policy.ts': `// ${notice}
export const TIMEOUT_FLOORS_MS: ReadonlyArray<readonly [RegExp, number]> = [
${floorLines((pattern, sec) => `  [new RegExp('^${pattern}$'), ${sec * 1000}],`)}
];
export const KEYED_SEND_PATH = new RegExp(${JSON.stringify(routePattern)});
export const MAX_RETRY_WAIT_MS = ${seconds * 1000};
export const PRE_APPLICATION_ERRORS = new Set([${list}]);
`,
  'senddart-python/senddart/_http_policy.py': `# ${notice}
import re

TIMEOUT_FLOORS = (
${floorLines((pattern, sec) => `    (re.compile(r"^${pattern}$"), ${sec}.0),`)}
)
KEYED_SEND_PATH = re.compile(${JSON.stringify(routePattern)})
MAX_RETRY_WAIT = ${seconds}.0
PRE_APPLICATION_ERRORS = (${list},)
`,
  'senddart-ruby/lib/senddart/http_policy.rb': `# frozen_string_literal: true
# ${notice}
module SendDart
  module HttpPolicy
    TIMEOUT_FLOORS = [
${floorLines((pattern, sec) => `      [%r{${pattern}\\z}, ${sec}],`)}
    ].freeze
    KEYED_SEND_PATH = Regexp.new('\\A' + ${JSON.stringify(routePattern.slice(1, -1))} + '\\z')
    MAX_BACKOFF_SECONDS = ${seconds}.0
    PRE_APPLICATION_ERRORS = [${list}].freeze
  end
end
`,
  'senddart-go/http_policy.go': `// ${notice}
package senddart

import (
	"regexp"
	"time"
)

var timeoutFloors = []struct {
	path  *regexp.Regexp
	floor time.Duration
}{
${floorLines((pattern, sec) => `	{regexp.MustCompile("${pattern}$"), ${sec} * time.Second},`)}
}

var idempotentSendPath = regexp.MustCompile(${JSON.stringify(routePattern)})

const maxBackoff = ${seconds} * time.Second

func preApplicationError(name string) bool {
	switch name {
	case ${list}:
		return true
	}
	return false
}
`,
  'senddart-java/src/main/java/com/senddart/http/HttpPolicy.java': `// ${notice}
package com.senddart.http;

import java.util.Arrays;
import java.util.List;

final class HttpPolicy {
    static final java.util.Map<java.util.regex.Pattern, java.time.Duration> TIMEOUT_FLOORS = java.util.Map.ofEntries(
${floors.map(([route, sec]) => `        java.util.Map.entry(java.util.regex.Pattern.compile(".*${route.replaceAll(':id', '[^/]+')}"), java.time.Duration.ofSeconds(${sec}))`).join(',\n')}
    );
    static final java.util.regex.Pattern KEYED_SEND_PATH = java.util.regex.Pattern.compile(${JSON.stringify(routePattern)});
    private HttpPolicy() {}
    static final long MAX_BACKOFF_MS = ${seconds * 1000}L;
    static final List<String> PRE_APPLICATION_ERRORS = java.util.Collections.unmodifiableList(Arrays.asList(${list}));
}
`,
  'senddart-dotnet/src/SendDart/HttpPolicy.cs': `// ${notice}
namespace SendDart;

internal static class HttpPolicy
{
    internal static readonly (System.Text.RegularExpressions.Regex Route, TimeSpan Floor)[] TimeoutFloors =
    {
${floorLines((pattern, sec) => `        (new(@"${pattern}$"), TimeSpan.FromSeconds(${sec})),`)}
    };
    internal static readonly System.Text.RegularExpressions.Regex KeyedSendPath = new(${JSON.stringify(routePattern)}, System.Text.RegularExpressions.RegexOptions.CultureInvariant);
    internal const int MaxWaitSeconds = ${seconds};
    internal static bool IsPreApplicationError(string? name) => name is ${errors.map(name => JSON.stringify(name)).join(' or ')};
}
`,
  'senddart-php/src/Transport/HttpPolicy.php': `<?php
// ${notice}
declare(strict_types=1);

namespace SendDart\\Transport;

final class HttpPolicy
{
    public const TIMEOUT_FLOORS = [
${floorLines((pattern, sec) => `        '~${pattern}$~' => ${sec},`)}
    ];
    public const KEYED_SEND_PATH = '~${routePattern}~D';
    public const MAX_BACKOFF_SECONDS = ${seconds}.0;
    public const PRE_APPLICATION_ERRORS = [${list}];
}
`,
  'senddart-rust/src/http_policy.rs': `// ${notice}
pub(crate) const TIMEOUT_FLOORS: &[(&str, u64)] = &[
${floors.map(([route, sec]) => `    ("${route}", ${sec}),`).join('\n')}
];
pub(crate) const KEYED_POST_ROUTES: &[&str] = &[
${routes.map(route => '    ' + JSON.stringify(route) + ',').join('\n')}
];
pub(crate) const MAX_BACKOFF_SECS: f64 = ${seconds}.0;
pub(crate) fn pre_application_error(name: Option<&str>) -> bool {
    matches!(
        name,
        Some(
            ${errors.map(name => JSON.stringify(name)).join('\n                | ')}
        )
    )
}
`,
};
// These packages run their transport conformance tests independently of the monorepo.
const corpus = readFileSync(new URL('scripts/http-recovery-corpus.json', root), 'utf8');
for (const path of [
  'senddart-go/testdata/http-recovery-corpus.json',
  'senddart-php/tests/fixtures/http-recovery-corpus.json',
  'senddart-python/tests/fixtures/http-recovery-corpus.json',
  'senddart-rust/src/http-recovery-corpus.json',
]) sources[path] = corpus;

for (const [path, source] of Object.entries(sources)) {
  const file = fileURLToPath(new URL(path, root));
  if (process.argv.includes('--check')) {
    if (readFileSync(file, 'utf8') !== source) throw new Error(`${path} is stale. Run node scripts/generate-http-policy.mjs`);
  } else {
    writeFileSync(file, source);
  }
}

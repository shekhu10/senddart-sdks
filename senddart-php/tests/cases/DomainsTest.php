<?php

declare(strict_types=1);

[$mb, $t] = make_client();

$mb->domains->create(['name' => 'example.com', 'capabilities' => ['receiving' => 'enabled']]);
check_same('domains.create: method', 'POST', $t->last()['method']);
check_same('domains.create: path', '/domains', $t->lastPath());
check_same('domains.create: body', ['name' => 'example.com', 'capabilities' => ['receiving' => 'enabled']], $t->lastJson());
check_auth('domains.create', $t->last());

$mb->domains->get('dom_1');
check_same('domains.get: path', '/domains/dom_1', $t->lastPath());

$mb->domains->list(['limit' => 3]);
check_same('domains.list: path', '/domains?limit=3', $t->lastPath());

$mb->domains->mxCheck('example.com');
check_same('domains.mxCheck: method', 'GET', $t->last()['method']);
check_same('domains.mxCheck: path', '/domains/mx-check?name=example.com', $t->lastPath());

// records.csv streams CSV text, not JSON
$t->queue(200, "Type,Host\r\nTXT,@\r\n");
$csv = $mb->domains->recordsCsv('dom_1');
check_same('domains.recordsCsv: raw CSV returned', "Type,Host\r\nTXT,@\r\n", $csv);
check_same('domains.recordsCsv: path', '/domains/dom_1/records.csv', $t->lastPath());
check_auth('domains.recordsCsv', $t->last());

$mb->domains->update('dom_1', ['click_tracking' => true, 'tls' => 'enforced']);
check_same('domains.update: method', 'PATCH', $t->last()['method']);
check_same('domains.update: body', ['click_tracking' => true, 'tls' => 'enforced'], $t->lastJson());

$mb->domains->verify('dom_1');
check_same('domains.verify: method', 'POST', $t->last()['method']);
check_same('domains.verify: path', '/domains/dom_1/verify', $t->lastPath());
check_same('domains.verify: no body', null, $t->last()['body']);

// ---- claim flow ----
$mb->domains->claim(['name' => 'example.com']);
check_same('domains.claim: path', '/domains/claim', $t->lastPath());
check_same('domains.claim: body', ['name' => 'example.com'], $t->lastJson());

$mb->domains->getClaim('dom_1');
check_same('domains.getClaim: path', '/domains/dom_1/claim', $t->lastPath());

$mb->domains->verifyClaim('dom_1');
check_same('domains.verifyClaim: method', 'POST', $t->last()['method']);
check_same('domains.verifyClaim: path', '/domains/dom_1/claim/verify', $t->lastPath());

// ---- one-click DNS (deprecated: the API answers 410 dns_setup_disabled) ----
// Each call still sends its request, and reports E_USER_DEPRECATED. Capture it
// with a temporary handler so the notice is asserted, not printed.
$deprecations = [];
set_error_handler(static function (int $errno, string $errstr) use (&$deprecations): bool {
    $deprecations[] = $errstr;
    return true;
}, E_USER_DEPRECATED);
try {
    $mb->domains->detectDns('dom_1');
    check_same('domains.detectDns: path', '/domains/dom_1/dns/detect', $t->lastPath());

    $mb->domains->applyCloudflareDns('dom_1', ['token' => 'cf_token']);
    check_same('domains.applyCloudflareDns: path', '/domains/dom_1/dns/cloudflare', $t->lastPath());
    check_same('domains.applyCloudflareDns: body', ['token' => 'cf_token'], $t->lastJson());

    $mb->domains->applyGoDaddyDns('dom_1', ['key' => 'k', 'secret' => 's']);
    check_same('domains.applyGoDaddyDns: path', '/domains/dom_1/dns/godaddy', $t->lastPath());

    $mb->domains->applyNamecheapDns('dom_1', ['apiUser' => 'u', 'apiKey' => 'k']);
    check_same('domains.applyNamecheapDns: path', '/domains/dom_1/dns/namecheap', $t->lastPath());
} finally {
    restore_error_handler();
}
check_same('domains DNS methods: one deprecation each', 4, count($deprecations));
foreach (['detectDns', 'applyCloudflareDns', 'applyGoDaddyDns', 'applyNamecheapDns'] as $i => $method) {
    check("domains.$method: deprecation names the method", str_contains($deprecations[$i] ?? '', "Domains::$method()"));
    check("domains.$method: deprecation explains the 410", str_contains($deprecations[$i] ?? '', '410 dns_setup_disabled'));
}
check('domains DNS methods: deprecation says removed in 2.0', str_contains($deprecations[0] ?? '', 'removed in 2.0'));
foreach (['detectDns', 'applyCloudflareDns', 'applyGoDaddyDns', 'applyNamecheapDns'] as $method) {
    $doc = (string) (new ReflectionMethod(\SendDart\Resources\Domains::class, $method))->getDocComment();
    check("domains.$method: @deprecated docblock", str_contains($doc, '@deprecated'));
}
check('domains.recordsCsv: not deprecated', !str_contains(
    (string) (new ReflectionMethod(\SendDart\Resources\Domains::class, 'recordsCsv'))->getDocComment(),
    '@deprecated'
));

$mb->domains->remove('dom_1');
check_same('domains.remove: method', 'DELETE', $t->last()['method']);
check_same('domains.remove: path', '/domains/dom_1', $t->lastPath());

<?php
declare(strict_types=1);

class RecoveryTransport extends \SendDart\Transport\CurlTransport
{
    public int $calls = 0;
    public array $requests = [];
    public function __construct(private array $case) { parent::__construct(30, 2); }
    protected function perform(string $method, string $url, array $headers, ?string $body): array
    {
        $this->requests[] = compact('method','url','headers','body');
        $this->calls++;
        return ['status'=>$this->calls===1 ? $this->case['status'] : 200,
            'body'=>json_encode($this->calls===1 ? $this->case['body'] : ['id'=>'em_retry']), 'retryAfter'=>'0'];
    }
    protected function sleepSeconds(float $seconds): void { }
}

$localCorpus = file_get_contents(__DIR__ . '/../fixtures/http-recovery-corpus.json');
$sharedCorpusPath = __DIR__ . '/../../../scripts/http-recovery-corpus.json';
if (is_file($sharedCorpusPath)) {
    check_same('recovery: package corpus matches source', file_get_contents($sharedCorpusPath), $localCorpus);
}
$cases = json_decode($localCorpus, true);
foreach ($cases as $case) {
    $transport = new RecoveryTransport($case);
    $headers = isset($case['key']) ? ['Idempotency-Key: '.$case['key']] : [];
    $result = $transport->request($case['method'], 'http://127.0.0.1'.$case['path'], $headers, '{}');
    check_same('recovery: '.$case['name'].' attempts', $case['attempts'], $transport->calls);
    check_same('recovery: '.$case['name'].' status', $case['attempts']===1 ? $case['status'] : 200, $result['status']);
    foreach ($transport->requests as $request) check_same('recovery: stable headers '.$case['name'], $headers, $request['headers']);
}

[$mb, $t] = make_client();
$t->queue(200, ['object'=>'email','id'=>'em_one']);
$mb->emails->receiving->reply('rcv_one', ['text'=>"a  b\n\n c"], ['idempotencyKey'=>'reply-1']);
check('recovery: reply key', in_array('Idempotency-Key: reply-1', $t->last()['headers'], true));
check_same('recovery: whitespace unchanged', "a  b\n\n c", $t->lastJson()['text']);
$t->queue(200, ['object'=>'email','id'=>'em_one']);
$mb->emails->receiving->forward('rcv_one', [], ['idempotencyKey'=>'forward-1']);
check('recovery: forward key', in_array('Idempotency-Key: forward-1', $t->last()['headers'], true));
$t->queue(200, ['custom_host'=>null,'status'=>'shared','checked_at'=>'2026-09-10T00:00:00Z']);
check_same('recovery: tracking status', 'shared', $mb->domains->trackingHealth('domain one')['status']);
check_same('recovery: tracking path', '/domains/domain%20one/tracking-health', $t->lastPath());
$error = \SendDart\Exceptions\SendDartException::fromResponse(422, ['statusCode'=>503,'id'=>'em_one','reserved'=>[['id'=>'em_one']],'unsent_count'=>0]);
check_same('recovery: HTTP status wins', 422, $error->getStatusCode());
check_same('recovery: original ID', 'em_one', $error->getId());
check_same('recovery: reserved prefix', [['id'=>'em_one']], $error->getReserved());
check_same('recovery: zero unattempted preserved', 0, $error->getUnsentCount());

// Inbox reply, forward and draft send honour Idempotency-Key (one send per key
// for 24h), so a generic 503 on them is retried exactly like POST /emails: only
// when a non-blank key was sent.
class InboxOutageTransport extends \SendDart\Transport\CurlTransport
{
    public array $requests = [];
    public function __construct() { parent::__construct(30, 2); }
    protected function perform(string $method, string $url, array $headers, ?string $body): array
    {
        $this->requests[] = compact('method', 'url', 'headers', 'body');
        return count($this->requests) === 1
            ? ['status' => 503, 'body' => 'proxy unavailable', 'retryAfter' => '0']
            : ['status' => 200, 'body' => '{"object":"email","id":"em_1","inbox_id":"inb_1","thread_id":"thr_1"}', 'retryAfter' => null];
    }
    protected function sleepSeconds(float $seconds): void { }
}

$inboxSends = [
    'reply' => ['/inboxes/inb_1/threads/thr_1/emails/msg_1/reply',
        fn ($mb, array $o) => $mb->inboxes->threads->reply('inb_1', 'thr_1', 'msg_1', ['text' => "a  b\n\n c"], $o)],
    'forward' => ['/inboxes/inb_1/threads/thr_1/emails/msg_1/forward',
        fn ($mb, array $o) => $mb->inboxes->threads->forward('inb_1', 'thr_1', 'msg_1', ['to' => ['c@x.com']], $o)],
    'draft send' => ['/inboxes/inb_1/drafts/drf_1/send',
        fn ($mb, array $o) => $mb->inboxes->drafts->send('inb_1', 'drf_1', $o)],
];
foreach ($inboxSends as $name => [$path, $send]) {
    $t = new InboxOutageTransport();
    try {
        $out = $send(\SendDart\SendDart::client('mb_test_key', ['transport' => $t]), ['idempotencyKey' => "{$name}-1"]);
    } catch (\SendDart\Exceptions\SendDartException $e) {
        $out = ['id' => 'raised ' . $e->getStatusCode()];
    }
    check_same("recovery: keyed inbox {$name} succeeds after a 503", 'em_1', $out['id']);
    check_same("recovery: keyed inbox {$name} retried once", 2, count($t->requests));
    foreach ($t->requests as $request) {
        check_same("recovery: keyed inbox {$name} method", 'POST', $request['method']);
        check(
            "recovery: keyed inbox {$name} path",
            str_ends_with((string) parse_url($request['url'], PHP_URL_PATH), $path)
        );
        check("recovery: keyed inbox {$name} key", in_array("Idempotency-Key: {$name}-1", $request['headers'], true));
        check_same("recovery: keyed inbox {$name} same payload", $t->requests[0]['body'], $request['body']);
    }
    foreach ([[], ['idempotencyKey' => null], ['idempotencyKey' => '   ']] as $options) {
        $t = new InboxOutageTransport();
        try {
            $send(\SendDart\SendDart::client('mb_test_key', ['transport' => $t]), $options);
            check("recovery: unkeyed inbox {$name} raises the 503", false);
        } catch (\SendDart\Exceptions\SendDartException $e) {
            check_same("recovery: unkeyed inbox {$name} raises the 503", 503, $e->getStatusCode());
        }
        check_same("recovery: unkeyed inbox {$name} not retried " . json_encode($options), 1, count($t->requests));
    }
}

$attempts = static function (string $path): int {
    $t = new InboxOutageTransport();
    $t->request('POST', 'http://127.0.0.1' . $path, ['Idempotency-Key: operation-1'], '{}');
    return count($t->requests);
};
check_same('recovery: keyed /emails retried', 2, $attempts('/emails'));
foreach (['', '/', '?trace=1'] as $suffix) {
    $expected = $attempts('/emails' . $suffix);
    foreach (['/inboxes/inb_1/threads/thr_1/emails/msg_1/reply', '/inboxes/inb_1/threads/thr_1/emails/msg_1/forward',
        '/inboxes/inb_1/drafts/idr_1/send', '/inboxes/inb%2F1/drafts/idr%201/send'] as $path) {
        check_same("recovery: {$path}{$suffix} retried like /emails{$suffix}", $expected, $attempts($path . $suffix));
    }
}

// Campaign send / continue and event send are keyed sends too: a generic 503 is
// retried with a key, never without, and only on the exact API path — with the
// client's own base URL path (default '/api') removed first.
$campaignSends = [
    'campaign send' => fn ($mb, array $o) => $mb->campaigns->send('c_1', [], $o),
    'campaign continue' => fn ($mb, array $o) => $mb->campaigns->continueSending('c_1', $o),
    'event send' => fn ($mb, array $o) => $mb->events->send(['event' => 'x', 'domain' => 'yourdomain.com', 'email' => 'u@example.com'], $o),
];
foreach ($campaignSends as $name => $send) {
    foreach ([[['idempotencyKey' => "{$name}-1"], 2], [[], 1]] as [$options, $expected]) {
        $t = new InboxOutageTransport();
        try {
            $send(\SendDart\SendDart::client('mb_test_key', ['transport' => $t]), $options);
        } catch (\SendDart\Exceptions\SendDartException $e) {
        }
        check_same("recovery: {$name} attempts " . json_encode($options), $expected, count($t->requests));
    }
}
foreach (['/campaigns' => 2, '/campaigns/c_1/test' => 2, '/events/send' => 2, '/events' => 1,
    '/automations/a_1/events/send' => 1, '/audiences/a_1/campaigns' => 1, '/campaigns/c_1/cancel' => 1,
    '/api/campaigns/c_1/send' => 2, '/api/events' => 1] as $path => $expected) {
    check_same("recovery: keyed POST {$path}", $expected, $attempts($path));
}
// A client with its own base URL path passes it to the default transport.
$custom = new \ReflectionProperty(\SendDart\Transport\CurlTransport::class, 'basePath');
$client = \SendDart\SendDart::client('mb_test_key', ['baseUrl' => 'https://proxy.test/v2/api/']);
$transport = (new \ReflectionProperty(\SendDart\Client::class, 'transport'))->getValue($client);
check_same('recovery: default transport learns the base URL path', '/v2/api', $custom->getValue($transport));


<?php

declare(strict_types=1);

namespace SendDart\Resources;

/**
 * Batch send — `$senddart->batch->send([...])`.
 */
class Batch extends Resource
{
    /**
     * Send up to 100 emails in one request. POST /emails/batch
     *
     * Batch items reject 'attachments' and 'scheduled_at' — send those
     * individually via `$senddart->emails->send()`.
     *
     * A batch is served one of two ways, chosen by SIZE alone, and BOTH are
     * success statuses — branch on the response, never on "no exception was
     * thrown":
     *  - 1-40 emails are sent INLINE (HTTP 200). The returned array has NO
     *    'queued' key at all — absent, never false. Every id in ['data'] has
     *    already been handed to the mail service.
     *  - 41-100 emails are QUEUED for the worker (HTTP 202). The array then
     *    also carries 'queued' => true and 'queued_count' (=== the number of
     *    ['data'] rows). The ids are real, but the emails are still
     *    'scheduled' and NOTHING has been transmitted yet; the worker sends
     *    them on its next tick. Test it with `$res['queued'] ?? false`.
     * A batch carrying an @test.senddart.com simulator recipient (in to, cc or
     * bcc) stays inline at any size.
     *
     * @param array $payloads A list of send-email payloads.
     * @param array $options  'idempotencyKey' to safely retry.
     * An inline batch that left some emails out (they could not be mailed at
     * all) still answers 200: 'data' holds the ones sent, in request order, and
     * 'errors' => [['index', 'name', 'message'], …] the rest. A batch that fails
     * part way throws, with getSent(), getSentCount(), getFailedIndex() and
     * getErrors() on the exception.
     *
     * @return array Always 'data'; plus 'queued' and 'queued_count' when queued,
     *               and 'errors' when some emails were left out.
     */
    public function send(array $payloads, array $options = []): array
    {
        return $this->client->request('POST', '/emails/batch', self::batchObjects($payloads), $options);
    }
}

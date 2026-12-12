<?php

declare(strict_types=1);

namespace SendDart\Resources;


/**
 * Unsent messages — `$senddart->inboxes->drafts`.
 */
class InboxDrafts extends Resource
{
    /**
     * Open a draft. A message has at most one open answer: asking again
     * returns it. POST /inboxes/:id/drafts
     *
     * @param array $payload 'mode' ('compose' default, 'reply', 'reply_all',
     *                       'forward'), 'email_id' (every mode but compose),
     *                       'to', 'cc', 'bcc', 'subject', 'html', 'text',
     *                       'attachments' ([['filename', 'content' (base64),
     *                       'content_type']]).
     */
    public function create(string $inboxId, array $payload = []): array
    {
        return $this->client->request('POST', '/inboxes/' . $this->client->pathSegment($inboxId) . '/drafts', $payload);
    }

    /** The inbox's drafts, most recently edited first. GET /inboxes/:id/drafts */
    public function list(string $inboxId, array $params = []): array
    {
        return $this->client->request('GET', '/inboxes/' . $this->client->pathSegment($inboxId) . '/drafts' . $this->paginationQuery($params));
    }

    /** Retrieve a draft. GET /inboxes/:id/drafts/:draftId */
    public function get(string $inboxId, string $draftId): array
    {
        return $this->client->request('GET', $this->draftPath($inboxId, $draftId));
    }

    /** Change 'to', 'cc', 'bcc', 'subject', 'html' or 'text'. PATCH /inboxes/:id/drafts/:draftId */
    public function update(string $inboxId, string $draftId, array $payload): array
    {
        return $this->client->request('PATCH', $this->draftPath($inboxId, $draftId), $payload);
    }

    /** Discard a draft. DELETE /inboxes/:id/drafts/:draftId */
    public function remove(string $inboxId, string $draftId): array
    {
        return $this->client->request('DELETE', $this->draftPath($inboxId, $draftId));
    }

    /**
     * Send the draft from the inbox address and file it in its conversation.
     * Needs a full-access key. POST /inboxes/:id/drafts/:draftId/send
     *
     * @param array $options 'idempotencyKey' — honoured here.
     * @return array{object: 'email', id: string, inbox_id: string, thread_id: string,
     *               suppressed: list<string>, skipped_attachments?: list<string>}
     *               As {@see InboxThreads::reply()}.
     */
    public function send(string $inboxId, string $draftId, array $options = []): array
    {
        return $this->client->request('POST', $this->draftPath($inboxId, $draftId) . '/send', null, $options);
    }

    private function draftPath(string $inboxId, string $draftId): string
    {
        return '/inboxes/' . $this->client->pathSegment($inboxId) . '/drafts/' . $this->client->pathSegment($draftId);
    }
}

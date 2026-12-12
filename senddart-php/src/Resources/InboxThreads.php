<?php

declare(strict_types=1);

namespace SendDart\Resources;


/**
 * Conversations and their emails — `$senddart->inboxes->threads`.
 */
class InboxThreads extends Resource
{
    /** Thread list / search filters, in the order they are sent. */
    private const QUERY = ['folder', 'label', 'query', 'from', 'to', 'start_date', 'end_date', 'unread', 'limit', 'after'];

    /**
     * One page of conversations, most recently active first.
     * GET /inboxes/:id/threads
     *
     * @param array $params 'folder' ('inbox' default, 'sent', 'archive',
     *                      'spam', 'trash'), 'label' (a label id), 'query'
     *                      (dashboard search syntax), 'from' / 'to' (string
     *                      or list), 'start_date' / 'end_date' (YYYY-MM-DD,
     *                      end exclusive), 'unread' (bool); paging 'limit' /
     *                      'after' ('before' is a 422 — threads page forward).
     */
    public function list(string $inboxId, array $params = []): array
    {
        return $this->client->request('GET', '/inboxes/' . $this->client->pathSegment($inboxId) . '/threads' . $this->listQuery($params, self::QUERY));
    }

    /**
     * Search conversations — same filters and answer as {@see list()}; looks
     * across Inbox, Sent and Archive unless 'folder' is spam or trash.
     * GET /inboxes/:id/threads/search
     */
    public function search(string $inboxId, array $params): array
    {
        return $this->client->request(
            'GET',
            '/inboxes/' . $this->client->pathSegment($inboxId) . '/threads/search' . $this->listQuery($params, self::QUERY)
        );
    }

    /** Retrieve a conversation. GET /inboxes/:id/threads/:threadId */
    public function get(string $inboxId, string $threadId): array
    {
        return $this->client->request('GET', $this->threadPath($inboxId, $threadId));
    }

    /**
     * Move, mark read or assign a conversation.
     * PATCH /inboxes/:id/threads/:threadId
     *
     * @param array $payload 'folder', 'read' (or 'unread', not both),
     *                       'assignee' (a teammate's address, or null).
     */
    public function update(string $inboxId, string $threadId, array $payload): array
    {
        return $this->client->request('PATCH', $this->threadPath($inboxId, $threadId), $payload);
    }

    /**
     * Move a conversation to Trash; one already in Trash is removed for good.
     * DELETE /inboxes/:id/threads/:threadId
     *
     * @return array{object: 'inbox_thread', id: string, inbox_id: string, deleted: bool, folder: 'trash'}
     */
    public function remove(string $inboxId, string $threadId): array
    {
        return $this->client->request('DELETE', $this->threadPath($inboxId, $threadId));
    }

    /** Add labels (['labels' => [ids]]); returns the thread. POST …/threads/:threadId/labels */
    public function addLabels(string $inboxId, string $threadId, array $payload): array
    {
        return $this->client->request('POST', $this->threadPath($inboxId, $threadId) . '/labels', $payload);
    }

    /** Make these the thread's only labels ([] clears); returns the thread. PUT …/threads/:threadId/labels */
    public function setLabels(string $inboxId, string $threadId, array $payload): array
    {
        return $this->client->request('PUT', $this->threadPath($inboxId, $threadId) . '/labels', $payload);
    }

    /** Take one label off the thread; returns the thread. DELETE …/threads/:threadId/labels/:labelId */
    public function removeLabel(string $inboxId, string $threadId, string $labelId): array
    {
        return $this->client->request('DELETE', $this->threadPath($inboxId, $threadId) . '/labels/' . $this->client->pathSegment($labelId));
    }

    /**
     * The conversation's messages, oldest first, as ['object' => 'list',
     * 'has_more' => bool, 'data' => [...]]. GET …/threads/:threadId/emails
     *
     * @param array $params 'limit' (1-100, default 100) and 'after' (the last
     *                      email 'id' of the previous page); call again while
     *                      'has_more' is true.
     */
    public function listEmails(string $inboxId, string $threadId, array $params = []): array
    {
        return $this->client->request('GET', $this->threadPath($inboxId, $threadId) . '/emails' . $this->listQuery($params, ['limit', 'after']));
    }

    /** One message of the conversation ('inbox_email'). GET …/threads/:threadId/emails/:emailId */
    public function getEmail(string $inboxId, string $threadId, string $emailId): array
    {
        return $this->client->request('GET', $this->emailPath($inboxId, $threadId, $emailId));
    }

    /**
     * Reply from the inbox address — to the sender, everyone with
     * 'reply_all' => true, or 'to'. Needs a full-access key.
     * POST …/emails/:emailId/reply
     *
     * @param array $payload 'html' or 'text' (or attachments), 'to', 'cc',
     *                       'bcc', 'subject', 'reply_all', 'attachments'.
     * @param array $options 'idempotencyKey' — honoured here.
     * @return array{object: 'email', id: string, inbox_id: string, thread_id: string,
     *               suppressed: list<string>, skipped_attachments?: list<string>}
     *               'suppressed': recipients left out because they are on the
     *               suppression list (always present, usually empty);
     *               'skipped_attachments': original files that could not be
     *               attached, by name (only when there were any).
     */
    public function reply(string $inboxId, string $threadId, string $emailId, array $payload, array $options = []): array
    {
        return $this->client->request('POST', $this->emailPath($inboxId, $threadId, $emailId) . '/reply', $payload, $options);
    }

    /**
     * Forward a message ('to' required); the original is quoted and its files
     * attached. Same answer and idempotency as {@see reply()}.
     * POST …/emails/:emailId/forward
     */
    public function forward(string $inboxId, string $threadId, string $emailId, array $payload, array $options = []): array
    {
        return $this->client->request('POST', $this->emailPath($inboxId, $threadId, $emailId) . '/forward', $payload, $options);
    }

    private function threadPath(string $inboxId, string $threadId): string
    {
        return '/inboxes/' . $this->client->pathSegment($inboxId) . '/threads/' . $this->client->pathSegment($threadId);
    }

    private function emailPath(string $inboxId, string $threadId, string $emailId): string
    {
        return $this->threadPath($inboxId, $threadId) . '/emails/' . $this->client->pathSegment($emailId);
    }
}

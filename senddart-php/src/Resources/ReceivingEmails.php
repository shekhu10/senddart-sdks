<?php

declare(strict_types=1);

namespace SendDart\Resources;


/**
 * Inbound (received) email — `$senddart->emails->receiving`.
 */
class ReceivingEmails extends Resource
{
    /**
     * List received emails. GET /emails/receiving
     *
     * @param array $params Cursor pagination (limit, after, before) plus
     *                      optional filters: received_for (only messages
     *                      received for that address), search (or its alias
     *                      query) and created_after / created_before (ISO
     *                      8601; malformed is a 422). With no limit and no
     *                      cursor the endpoint returns up to 1000 rows in one
     *                      response instead of a 20-row page.
     */
    public function list(array $params = []): array
    {
        return $this->client->request('GET', '/emails/receiving' . $this->paginationQuery(
            $params,
            ['received_for', 'search', 'query', 'created_after', 'created_before']
        ));
    }

    /**
     * Per-address inbound stats (totals, replies, last received).
     * Not paginated. GET /emails/receiving/addresses
     */
    public function listAddresses(): array
    {
        return $this->client->request('GET', '/emails/receiving/addresses');
    }

    /** Retrieve a received email (includes 'read' and 'read_at'). GET /emails/receiving/:id */
    public function get(string $id): array
    {
        return $this->client->request('GET', '/emails/receiving/' . $this->client->pathSegment($id));
    }

    /**
     * List a received email's attachments. GET /emails/receiving/:id/attachments
     *
     * @param array $params Optional cursor pagination (limit, after, before).
     *                      With neither limit nor after the whole list comes
     *                      back in one page, still capped at 1000 rows;
     *                      'has_more' is true when that cap truncated it.
     */
    public function listAttachments(string $id, array $params = []): array
    {
        return $this->client->request(
            'GET',
            '/emails/receiving/' . $this->client->pathSegment($id) . '/attachments' . $this->paginationQuery($params)
        );
    }

    /**
     * Download one attachment of a received email as raw bytes.
     * GET /emails/receiving/:id/attachments/:attachmentId — this route streams
     * the binary file (not JSON), so a raw string is returned.
     */
    public function getAttachment(string $id, string $attachmentId): string
    {
        return $this->client->requestRaw(
            'GET',
            '/emails/receiving/' . $this->client->pathSegment($id) . '/attachments/' . $this->client->pathSegment($attachmentId)
        );
    }

    /**
     * Download the original RFC822/MIME message as raw bytes.
     * GET /emails/receiving/:id/raw — streams `message/rfc822` as a string.
     */
    public function getRaw(string $id): string
    {
        return $this->client->requestRaw('GET', '/emails/receiving/' . $this->client->pathSegment($id) . '/raw');
    }

    /**
     * Forward a received email. Needs a full-access key (a sending-only key
     * is a 401 restricted_api_key). POST /emails/receiving/:id/forward
     *
     * @param array $payload ['from' => verified sender (required), 'to' => …, 'subject' => …]
     * @return array{object: 'email', id: string, skipped_attachments?: list<string>}
     *               'skipped_attachments': the original files that could not be
     *               attached, by name (only when there were any).
     */
    public function forward(string $id, array $payload, array $options = []): array
    {
        return $this->client->request('POST', '/emails/receiving/' . $this->client->pathSegment($id) . '/forward', $payload, $options);
    }

    /**
     * Reply to a received email's sender, threaded into the same conversation
     * (In-Reply-To the received message; subject defaults to `Re: …`). Needs
     * a full-access key (a sending-only key is a 401 restricted_api_key).
     * POST /emails/receiving/:id/reply
     *
     * @param array $payload ['from' => …, 'html' => …, 'text' => …, 'subject' => …]
     */
    public function reply(string $id, array $payload, array $options = []): array
    {
        return $this->client->request('POST', '/emails/receiving/' . $this->client->pathSegment($id) . '/reply', $payload, $options);
    }

    /**
     * Mark a received email read or unread. PATCH /emails/receiving/:id
     *
     * @param array $payload ['read' => bool]
     *
     * @return array The full received email, including 'read' (bool) and
     *               'read_at' (ISO 8601 or null).
     */
    public function update(string $id, array $payload): array
    {
        return $this->client->request('PATCH', '/emails/receiving/' . $this->client->pathSegment($id), $payload);
    }

    /** Delete a received email. DELETE /emails/receiving/:id */
    public function remove(string $id): array
    {
        return $this->client->request('DELETE', '/emails/receiving/' . $this->client->pathSegment($id));
    }
}

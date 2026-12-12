package com.senddart.resources;

import com.senddart.SendDartResponse;
import com.senddart.http.ApiClient;
import com.senddart.requests.UpdateInboxAgentRequest;

/**
 * An inbox's AI agent settings — {@code senddart.inboxes().agent()}:
 * {@code { object: 'inbox_agent', inbox_id, instructions, actions, tone:
 * { length, register }, available_actions, updated_at }} (defaults until first
 * saved). Settings only: nothing acts on them by itself.
 */
public final class InboxAgent extends Resource {
    InboxAgent(ApiClient api) { super(api); }

    /** {@code GET /inboxes/:id/agent} */
    public SendDartResponse get(String inboxId) {
        return api.request("GET", "/inboxes/" + api.pathSegment(inboxId) + "/agent");
    }

    /** Change some of the settings. Answers the agent. {@code PATCH /inboxes/:id/agent} */
    public SendDartResponse update(String inboxId, UpdateInboxAgentRequest request) {
        return api.request("PATCH", "/inboxes/" + api.pathSegment(inboxId) + "/agent", request);
    }
}

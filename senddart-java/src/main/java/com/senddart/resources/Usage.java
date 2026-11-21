package com.senddart.resources;

import com.senddart.SendDartResponse;
import com.senddart.http.ApiClient;

/** The account's usage meters and limits — {@code senddart.usage()}. Read-only. */
public final class Usage extends Resource {
    public Usage(ApiClient api) { super(api); }

    /**
     * {@code { object: 'usage', transactional, marketing, team }}:
     * {@code transactional} has {@code plan} ({@code id}, {@code name}),
     * {@code monthly} and {@code daily} ({@code used}, {@code limit},
     * {@code received}) and {@code webhook_endpoints} ({@code used},
     * {@code limit}, or {@code null}); {@code marketing} has {@code plan},
     * {@code contacts}, {@code segments} and {@code broadcasts}
     * ({@code "unlimited"}); {@code team} has {@code ai_credits},
     * {@code automation_runs}, {@code domains}, {@code inboxes} and
     * {@code retention_days}. A {@code limit} of {@code null} means unlimited.
     * Any key that can read. {@code GET /usage}
     */
    public SendDartResponse get() {
        return api.request("GET", "/usage");
    }
}

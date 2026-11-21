package com.senddart.resources;

import com.senddart.SendDartResponse;
import com.senddart.http.ApiClient;

/** The account that owns the API key — {@code senddart.account()}. Read-only. */
public final class Account extends Resource {
    public Account(ApiClient api) { super(api); }

    /**
     * The calling account: {@code id} (a number), {@code email}, {@code plan}
     * (the EFFECTIVE plan — a lapsed paid plan already reads as the plan the
     * account is capped at), {@code stored_plan}, {@code plan_expires_at}
     * (or {@code null}), {@code account_status} ({@code active},
     * {@code suspended} or {@code closed}), {@code timezone_name},
     * {@code timezone_offset} (both may be {@code null}) and
     * {@code created_at}. Needs read scope. {@code GET /user}
     */
    public SendDartResponse get() {
        return api.request("GET", "/user");
    }
}

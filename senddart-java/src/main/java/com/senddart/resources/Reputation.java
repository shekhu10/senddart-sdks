package com.senddart.resources;

import com.senddart.SendDartResponse;
import com.senddart.http.ApiClient;

/** The account's sending capacity — {@code senddart.reputation()}. Read-only. */
public final class Reputation extends Resource {
    public Reputation(ApiClient api) { super(api); }

    /**
     * {@code { object: 'sending_capacity', account, domains, support_email }}:
     * {@code account} is one scope and {@code domains} a list of them. Each
     * scope has {@code scope} ({@code "account"} | {@code "domain"}; a domain
     * scope adds {@code domain_id}, {@code domain_name} and {@code domain_key}),
     * {@code status} ({@code healthy} | {@code watch} | {@code throttled} |
     * {@code paused} | {@code blocked}), {@code label}, {@code summary},
     * {@code reason} (or {@code null}), {@code cause} ({@code complaints} |
     * {@code bounces} | {@code review}, or {@code null}), {@code stage},
     * {@code max_stage}, {@code sending} (boolean), {@code hourly} and
     * {@code daily} ({@code limit}, {@code used}, {@code remaining},
     * {@code resets_at}), {@code next_stage} ({@code stage},
     * {@code hourly_limit}, {@code daily_limit}, {@code requires} and
     * {@code progress} — each {@code days_since_first_send},
     * {@code accepted_emails} — or {@code null}), {@code lifted_by}
     * ({@code next_stage} | {@code window} | {@code recovery} | {@code review}
     * | {@code retry}, or {@code null}), {@code lifts_when} (or {@code null})
     * and {@code first_send_at} (ISO 8601, or {@code null}). A {@code limit}
     * of {@code null} means no limit. Every enum-like value is a plain string —
     * treat the lists above as open sets. Any key that can read.
     * {@code GET /reputation}
     */
    public SendDartResponse get() {
        return api.request("GET", "/reputation");
    }
}

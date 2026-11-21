package com.senddart.requests;

import com.senddart.json.JsonPayload;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Body of {@code POST /campaigns/:id/followups} and
 * {@code PATCH /campaigns/:id/followups/:followupId} — a managed follow-up on
 * a campaign that is already {@code sending} or {@code sent} (at most 5 active
 * per campaign). Both routes validate the same full body, so an update sends
 * every field again, not just the changed ones.
 *
 * <p>This is not {@link CampaignFollowup}, which is the draft-time follow-up
 * set inside {@code CreateCampaignRequest} / {@code UpdateCampaignRequest}.
 */
public final class CampaignFollowupRequest implements JsonPayload {
    public static final String CONDITION_DELIVERED = "delivered";
    public static final String CONDITION_OPENED = "opened";
    public static final String CONDITION_CLICKED = "clicked";
    public static final String CONDITION_REPLIED = "replied";

    private final Map<String, Object> body;

    private CampaignFollowupRequest(Map<String, Object> body) { this.body = body; }

    public static Builder builder() { return new Builder(); }

    @Override
    public Map<String, Object> toMap() { return Collections.unmodifiableMap(body); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();

        /**
         * Required. Who gets it: {@link #CONDITION_DELIVERED},
         * {@link #CONDITION_OPENED}, {@link #CONDITION_CLICKED} or
         * {@link #CONDITION_REPLIED}.
         */
        public Builder condition(String condition) { m.put("condition", condition); return this; }
        /** Required. Whole days to wait after the match, 0–7. */
        public Builder delayDays(int delayDays) { m.put("delay_days", delayDays); return this; }
        /** Required. Extra hours to wait, 0–23. */
        public Builder delayHours(int delayHours) { m.put("delay_hours", delayHours); return this; }
        /** Required. The follow-up's HTML body. */
        public Builder html(String html) { m.put("html", html); return this; }
        /** Optional; omitted or empty reuses the campaign's subject. */
        public Builder subject(String subject) { m.put("subject", subject); return this; }
        /** Optional; {@code true} keeps sending to contacts who match later, too. */
        public Builder autoFollowup(boolean autoFollowup) { m.put("auto_followup", autoFollowup); return this; }
        /**
         * Update only: {@code true} also re-sends the edited follow-up to
         * contacts who already received the previous version.
         */
        public Builder resendPreviouslySent(boolean resend) { m.put("resend_previously_sent", resend); return this; }

        public CampaignFollowupRequest build() { return new CampaignFollowupRequest(new LinkedHashMap<>(m)); }
    }
}

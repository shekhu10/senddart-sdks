package com.senddart.requests;

import java.util.Arrays;
import java.util.List;

/**
 * Params for {@code GET /emails}: cursor pagination plus optional server-side
 * {@code campaign_id} / {@code automation_id} / {@code source} /
 * {@code domain_id} / {@code status} / {@code search} / {@code folder} /
 * {@code engagement} / {@code campaign_scope} / {@code created_after} /
 * {@code created_before} / {@code statuses} / {@code api_key_id} /
 * {@code query} filters.
 */
public final class ListEmailsParams {
    /**
     * The only legal {@code folder} values — the API rejects any other value
     * with a {@code 422 validation_error}.
     */
    public static final String FOLDER_OUTBOX = "outbox";
    public static final String FOLDER_SENT = "sent";
    public static final String FOLDER_SCHEDULED = "scheduled";
    public static final String FOLDER_FAILED = "failed";

    /** {@code engagement} values — emails with at least this event. */
    public static final String ENGAGEMENT_DELIVERED = "delivered";
    public static final String ENGAGEMENT_OPENED = "opened";
    public static final String ENGAGEMENT_CLICKED = "clicked";
    public static final String ENGAGEMENT_REPLIED = "replied";
    public static final String ENGAGEMENT_BOUNCED = "bounced";
    public static final String ENGAGEMENT_COMPLAINED = "complained";

    /** {@code campaign_scope}: one-off sends only — campaign mail excluded. */
    public static final String CAMPAIGN_SCOPE_DIRECT = "direct";

    private final Integer limit;
    private final String after;
    private final String before;
    private final String campaignId;
    private final String automationId;
    private final String source;
    private final String domainId;
    private final String status;
    private final String search;
    private final String folder;
    private final String engagement;
    private final String campaignScope;
    private final String createdAfter;
    private final String createdBefore;
    private final String statuses;
    private final String apiKeyId;
    private final String query;

    private ListEmailsParams(Builder b) {
        this.limit = b.limit;
        this.after = b.after;
        this.before = b.before;
        this.campaignId = b.campaignId;
        this.automationId = b.automationId;
        this.source = b.source;
        this.domainId = b.domainId;
        this.status = b.status;
        this.search = b.search;
        this.folder = b.folder;
        this.engagement = b.engagement;
        this.campaignScope = b.campaignScope;
        this.createdAfter = b.createdAfter;
        this.createdBefore = b.createdBefore;
        this.statuses = b.statuses;
        this.apiKeyId = b.apiKeyId;
        this.query = b.query;
    }

    public static Builder builder() { return new Builder(); }

    public Integer getLimit() { return limit; }
    public String getAfter() { return after; }
    public String getBefore() { return before; }
    public String getCampaignId() { return campaignId; }
    public String getAutomationId() { return automationId; }
    public String getSource() { return source; }
    public String getDomainId() { return domainId; }
    public String getStatus() { return status; }
    public String getSearch() { return search; }
    public String getFolder() { return folder; }
    public String getEngagement() { return engagement; }
    public String getCampaignScope() { return campaignScope; }
    public String getCreatedAfter() { return createdAfter; }
    public String getCreatedBefore() { return createdBefore; }
    /** The comma-separated {@code statuses} filter as it goes on the wire, or {@code null}. */
    public String getStatuses() { return statuses; }
    public String getApiKeyId() { return apiKeyId; }
    public String getQuery() { return query; }

    public static final class Builder {
        private Integer limit;
        private String after;
        private String before;
        private String campaignId;
        private String automationId;
        private String source;
        private String domainId;
        private String status;
        private String search;
        private String folder;
        private String engagement;
        private String campaignScope;
        private String createdAfter;
        private String createdBefore;
        private String statuses;
        private String apiKeyId;
        private String query;

        /** Page size — an integer 1–100 (the API defaults to 20). */
        public Builder limit(int limit) { this.limit = limit; return this; }
        public Builder after(String after) { this.after = after; return this; }
        public Builder before(String before) { this.before = before; return this; }
        /** Only emails sent by this campaign (takes precedence over the other source filters). */
        public Builder campaignId(String campaignId) { this.campaignId = campaignId; return this; }
        /** Only emails sent by this automation. Ignored when {@code campaignId} is set. */
        public Builder automationId(String automationId) { this.automationId = automationId; return this; }
        /**
         * {@code "individual"} restricts to one-off sends (no campaign/automation);
         * {@code "api"} narrows to one-off sends made with an API key (including
         * mail sent before the send origin was recorded); {@code "dashboard"}
         * narrows to one-off mail composed in the dashboard (composer, inbox
         * replies/forwards). Only honoured when neither {@code campaignId} nor
         * {@code automationId} is set.
         */
        public Builder source(String source) { this.source = source; return this; }
        /** Only emails sent from this sending domain (domain id); composes with the source filters. */
        public Builder domainId(String domainId) { this.domainId = domainId; return this; }
        /**
         * Only emails in this status — one of {@code bounced}, {@code canceled},
         * {@code clicked}, {@code complained}, {@code delivered},
         * {@code delivery_delayed}, {@code failed}, {@code opened},
         * {@code queued}, {@code replied}, {@code scheduled}, {@code sent},
         * {@code suppressed}. An unknown status is a {@code 422 validation_error}.
         * Merged with {@link #statuses}.
         */
        public Builder status(String status) { this.status = status; return this; }
        /** Substring search across recipients, subject and sender. */
        public Builder search(String search) { this.search = search; return this; }
        /**
         * Mailbox folder: {@link ListEmailsParams#FOLDER_OUTBOX},
         * {@link ListEmailsParams#FOLDER_SENT},
         * {@link ListEmailsParams#FOLDER_SCHEDULED}, or
         * {@link ListEmailsParams#FOLDER_FAILED} — any other value is a
         * {@code 422 validation_error}.
         */
        public Builder folder(String folder) { this.folder = folder; return this; }
        /**
         * Only emails with this engagement: one of the
         * {@code ListEmailsParams.ENGAGEMENT_*} values ({@code delivered},
         * {@code opened}, {@code clicked}, {@code replied}, {@code bounced},
         * {@code complained}).
         */
        public Builder engagement(String engagement) { this.engagement = engagement; return this; }
        /** {@link ListEmailsParams#CAMPAIGN_SCOPE_DIRECT} keeps one-off sends only (no campaign mail). */
        public Builder campaignScope(String campaignScope) { this.campaignScope = campaignScope; return this; }
        /**
         * Only emails created after this ISO 8601 date-time, e.g.
         * {@code "2026-01-31T00:00:00Z"} (a malformed value is a 422). Named
         * {@code created_*} because {@code after}/{@code before} are the cursors.
         */
        public Builder createdAfter(String createdAfter) { this.createdAfter = createdAfter; return this; }
        /** Only emails created before this ISO 8601 date-time; must be later than {@code createdAfter}. */
        public Builder createdBefore(String createdBefore) { this.createdBefore = createdBefore; return this; }
        /**
         * Only emails in any of these statuses (Resend's {@code statuses}; sent
         * comma-separated). Same vocabulary as {@link #status(String)}.
         */
        public Builder statuses(String... statuses) { return statuses(Arrays.asList(statuses)); }
        public Builder statuses(List<String> statuses) {
            this.statuses = statuses == null || statuses.isEmpty() ? null : String.join(",", statuses);
            return this;
        }
        /** Only emails sent with this API key (its numeric id, as {@code apiKeys().list()} shows it). */
        public Builder apiKeyId(String apiKeyId) { this.apiKeyId = apiKeyId; return this; }
        /** Resend's name for {@link #search(String)}; the server reads {@code search} first. */
        public Builder query(String query) { this.query = query; return this; }

        public ListEmailsParams build() { return new ListEmailsParams(this); }
    }
}

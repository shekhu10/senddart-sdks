package com.senddart.requests;

import com.senddart.http.Query;

import java.util.Arrays;
import java.util.List;

/**
 * Query for {@code GET /emails/metrics}: a window of whole UTC days
 * ({@code start_date} / {@code end_date}, {@code YYYY-MM-DD}; the default is
 * the last 7 days ending today and a window is at most 92 days), the
 * {@code dimensions} to split by ({@code period}, {@code domain},
 * {@code campaign}; {@code broadcast} is accepted as {@code campaign}), and
 * optional {@code domain_id} / {@code campaign_id} narrowing (several ids are
 * sent comma-separated). A bad date, an unknown dimension or a window over 92
 * days is a {@code 422 validation_error}.
 */
public final class EmailMetricsParams {
    public static final String DIMENSION_PERIOD = "period";
    public static final String DIMENSION_DOMAIN = "domain";
    public static final String DIMENSION_CAMPAIGN = "campaign";

    private final String startDate;
    private final String endDate;
    private final String dimensions;
    private final String domainId;
    private final String campaignId;

    private EmailMetricsParams(Builder b) {
        this.startDate = b.startDate;
        this.endDate = b.endDate;
        this.dimensions = b.dimensions;
        this.domainId = b.domainId;
        this.campaignId = b.campaignId;
    }

    public static Builder builder() { return new Builder(); }

    public String getStartDate() { return startDate; }
    public String getEndDate() { return endDate; }
    /** The comma-separated dimensions as they go on the wire, or {@code null}. */
    public String getDimensions() { return dimensions; }
    public String getDomainId() { return domainId; }
    public String getCampaignId() { return campaignId; }

    /** Append these params to a query string being built. */
    public void applyTo(Query q) {
        q.add("start_date", startDate).add("end_date", endDate).add("dimensions", dimensions)
         .add("domain_id", domainId).add("campaign_id", campaignId);
    }

    public static final class Builder {
        private String startDate;
        private String endDate;
        private String dimensions;
        private String domainId;
        private String campaignId;

        /** First UTC day, {@code YYYY-MM-DD} (default: six days before {@code endDate}). */
        public Builder startDate(String startDate) { this.startDate = startDate; return this; }
        /** Last UTC day, inclusive, {@code YYYY-MM-DD} (default: today). */
        public Builder endDate(String endDate) { this.endDate = endDate; return this; }
        /** Split rows by any of the {@code DIMENSION_*} values; none gives one total row. */
        public Builder dimensions(String... dimensions) { return dimensions(Arrays.asList(dimensions)); }
        public Builder dimensions(List<String> dimensions) { this.dimensions = joined(dimensions); return this; }
        /** Only mail sent from these sending domains (domain ids). */
        public Builder domainId(String... domainIds) { return domainId(Arrays.asList(domainIds)); }
        public Builder domainId(List<String> domainIds) { this.domainId = joined(domainIds); return this; }
        /** Only mail of these campaigns (campaign ids; Resend's {@code broadcast_id}). */
        public Builder campaignId(String... campaignIds) { return campaignId(Arrays.asList(campaignIds)); }
        public Builder campaignId(List<String> campaignIds) { this.campaignId = joined(campaignIds); return this; }

        public EmailMetricsParams build() { return new EmailMetricsParams(this); }
    }

    private static String joined(List<String> values) {
        return values == null || values.isEmpty() ? null : String.join(",", values);
    }
}

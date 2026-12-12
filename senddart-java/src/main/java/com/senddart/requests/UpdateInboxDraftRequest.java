package com.senddart.requests;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Body of {@code PATCH /inboxes/:id/drafts/:draft_id}: any of {@code to},
 * {@code cc}, {@code bcc}, {@code subject}, {@code html}, {@code text} (at
 * least one). Recipients are checked when the draft is sent.
 */
public final class UpdateInboxDraftRequest extends RequestBody {

    private UpdateInboxDraftRequest(Map<String, Object> body) { super(body); }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();
        private final InboxMessageFields inboxMessageFields = new InboxMessageFields(m);

        public Builder to(String... to) { return to(Arrays.asList(to)); }
        public Builder to(List<String> to) { inboxMessageFields.to(to); return this; }
        public Builder cc(String... cc) { return cc(Arrays.asList(cc)); }
        public Builder cc(List<String> cc) { inboxMessageFields.cc(cc); return this; }
        public Builder bcc(String... bcc) { return bcc(Arrays.asList(bcc)); }
        public Builder bcc(List<String> bcc) { inboxMessageFields.bcc(bcc); return this; }
        public Builder subject(String subject) { inboxMessageFields.subject(subject); return this; }
        public Builder html(String html) { inboxMessageFields.html(html); return this; }
        public Builder text(String text) { inboxMessageFields.text(text); return this; }

        public UpdateInboxDraftRequest build() { return new UpdateInboxDraftRequest(m); }
    }
}

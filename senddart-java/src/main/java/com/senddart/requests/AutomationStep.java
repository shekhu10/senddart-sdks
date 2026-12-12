package com.senddart.requests;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * An automation step input, used inline on automation create and as the body
 * of {@code POST /automations/:id/steps}. {@code key} is the handle
 * connections reference.
 *
 * <p>Create paths ONLY. Editing an existing step takes
 * {@link UpdateAutomationStepRequest} instead, which has no {@code key}
 * because {@code PATCH /automations/:id/steps/:stepId} ignores one.
 */
public final class AutomationStep extends RequestBody {

    private AutomationStep(Map<String, Object> body) { super(body); }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();
        private final AutomationFields automationFields = new AutomationFields(m);

        /** Step type, e.g. {@code trigger}, {@code send_email}, {@code wait}, {@code condition}. */
        public Builder type(String type) { automationFields.type(type); return this; }
        /**
         * Handle used by connections to reference this step. Defaults to the
         * step id when omitted, and is CREATE-ONLY: {@code PATCH
         * /automations/:id/steps/:stepId} forwards only {@code type} and
         * {@code config} to storage, so a key sent there is silently dropped.
         * Delete and re-add the step to re-key it.
         */
        public Builder key(String key) { m.put("key", key); return this; }

        /** Set one config entry. */
        public Builder config(String key, Object value) { automationFields.config(key, value); return this; }

        public Builder config(Map<String, Object> config) { automationFields.config(config); return this; }

        public AutomationStep build() { return new AutomationStep(m); }
    }
}

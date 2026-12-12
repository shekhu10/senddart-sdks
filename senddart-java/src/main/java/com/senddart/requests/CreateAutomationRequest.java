package com.senddart.requests;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Body of {@code POST /automations} (DOMAIN-FIRST):
 * {@link Builder#domain(String)} is REQUIRED — the sending domain this
 * automation belongs to. Only {@code events().send(...)} calls carrying the
 * same {@code domain} trigger it.
 */
public final class CreateAutomationRequest extends RequestBody {

    private CreateAutomationRequest(Map<String, Object> body) { super(body); }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();
        private final AutomationFields automationFields = new AutomationFields(m);

        public Builder name(String name) { automationFields.name(name); return this; }
        /** REQUIRED. The sending domain this automation belongs to. */
        public Builder domain(String domain) { automationFields.domain(domain); return this; }
        /**
         * The event that starts a run: {@code contact.created}, the built-in
         * scheduled trigger {@code senddart:schedule} (requires
         * {@link #triggerConfig}), an engagement event ({@code email.opened},
         * {@code email.clicked}, {@code email.replied}, {@code email.bounced},
         * {@code email.delivered}), or any custom event name sent via
         * {@code events().send(...)}. Usually supplied as a steps[0] trigger
         * step instead.
         */
        public Builder trigger(String trigger) { automationFields.trigger(trigger); return this; }
        /**
         * Schedule for the {@code senddart:schedule} trigger — required with
         * that trigger; not accepted on any other.
         *
         * @param at ISO 8601 instant the automation fires (future, at most 366 days ahead)
         * @param timezone IANA timezone the schedule was picked in, e.g. {@code "America/New_York"}
         */
        public Builder triggerConfig(String at, String timezone) { automationFields.triggerConfig(at, timezone); return this; }
        /** Initial status: {@code "enabled"} or {@code "disabled"} (default disabled). */
        public Builder status(String status) { automationFields.status(status); return this; }

        /** Append an inline step; give steps a {@code key} to reference them from connections. */
        @SuppressWarnings("unchecked")
        public Builder step(AutomationStep step) {
            ((List<Object>) m.computeIfAbsent("steps", k -> new ArrayList<>())).add(step);
            return this;
        }

        public Builder steps(List<AutomationStep> steps) {
            m.put("steps", new ArrayList<>(steps));
            return this;
        }

        public Builder connection(AutomationConnection connection) { automationFields.connection(connection); return this; }

        public Builder connections(List<AutomationConnection> connections) { automationFields.connections(connections); return this; }

        public CreateAutomationRequest build() { return new CreateAutomationRequest(m); }
    }
}

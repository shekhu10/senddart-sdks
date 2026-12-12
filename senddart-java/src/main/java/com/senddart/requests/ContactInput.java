package com.senddart.requests;

import java.util.LinkedHashMap;
import java.util.Map;

/** A single contact in a bulk import (no audienceId — it's on the call). */
public final class ContactInput extends RequestBody {

    private ContactInput(Map<String, Object> body) { super(body); }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();
        private final ContactFields contactFields = new ContactFields(m);

        public Builder email(String email) { contactFields.email(email); return this; }
        public Builder firstName(String firstName) { contactFields.firstName(firstName); return this; }
        public Builder lastName(String lastName) { contactFields.lastName(lastName); return this; }
        public Builder unsubscribed(boolean unsubscribed) { contactFields.unsubscribed(unsubscribed); return this; }

        public Builder property(String key, Object value) { contactFields.property(key, value); return this; }

        public ContactInput build() { return new ContactInput(m); }
    }
}

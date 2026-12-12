package com.senddart.requests;

import java.util.LinkedHashMap;
import java.util.Map;

final class ContactFields extends RequestFields {

    ContactFields(Map<String, Object> fields) { super(fields); }

    void email(String email) {
        values.put("email", email);
    }

    void firstName(String firstName) {
        values.put("first_name", firstName);
    }

    void lastName(String lastName) {
        values.put("last_name", lastName);
    }

    void unsubscribed(boolean unsubscribed) {
        values.put("unsubscribed", unsubscribed);
    }

    void property(String key, Object value) {
        putEntry("properties", key, value);
    }

    void properties(Map<String, Object> properties) {
        values.put("properties", new LinkedHashMap<>(properties));
    }
}

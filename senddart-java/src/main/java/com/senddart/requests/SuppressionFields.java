package com.senddart.requests;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class SuppressionFields extends RequestFields {

    SuppressionFields(Map<String, Object> fields) { super(fields); }

    void emails(List<String> emails) {
        values.put("emails", new ArrayList<>(emails));
    }
}

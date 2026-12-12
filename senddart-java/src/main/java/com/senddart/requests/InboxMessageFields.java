package com.senddart.requests;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class InboxMessageFields extends MessageFields {

    InboxMessageFields(Map<String, Object> fields) { super(fields); }

    void cc(List<String> cc) {
        values.put("cc", new ArrayList<>(cc));
    }

    void bcc(List<String> bcc) {
        values.put("bcc", new ArrayList<>(bcc));
    }

    void attachments(List<Attachment> attachments) {
        values.put("attachments", new ArrayList<>(attachments));
    }
}

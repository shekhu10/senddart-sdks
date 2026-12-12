package com.senddart.requests;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

class MessageFields extends RequestFields {

    MessageFields(Map<String, Object> fields) { super(fields); }

    void to(List<String> to) {
        values.put("to", new ArrayList<>(to));
    }

    void subject(String subject) {
        values.put("subject", subject);
    }

    void html(String html) {
        values.put("html", html);
    }

    void text(String text) {
        values.put("text", text);
    }

    void from(String from) {
        values.put("from", from);
    }

    void replyTo(String... replyTo) {
        values.put("reply_to", Arrays.asList(replyTo));
    }
}

package com.senddart.http;

import com.senddart.SendDartException;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** Percent-encoding helpers for path segments and query values. */
public final class Urls {
    private Urls() {}

    /**
     * Percent-encode a value for use as a URL path segment or query value, so
     * an id like {@code "../api-keys"} can never traverse to a different
     * endpoint (mirrors the Node SDK's encoding of every interpolated id).
     */
    public static String encode(String value) {
        return URLEncoder.encode(String.valueOf(value), StandardCharsets.UTF_8).replace("+", "%20");
    }

    /**
     * {@link #encode} for one path segment (an id), refusing the three values
     * encoding leaves as they are and that would address another resource: an
     * empty id (the collection), {@code "."} and {@code ".."} (the parent).
     *
     * @throws SendDartException {@code validation_error} with status 0, before
     *         any request is sent
     */
    public static String segment(String value) {
        return segment(value, null);
    }

    static String segment(String value, String locale) {
        if ("".equals(value) || ".".equals(value) || "..".equals(value)) {
            throw new SendDartException(0, "validation_error",
                    LocaleMessages.message(locale, "validation.pathId", "An id in the request path is empty, \".\" or \"..\" — nothing was sent."));
        }
        return encode(value);
    }
}

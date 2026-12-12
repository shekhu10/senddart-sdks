package com.senddart.requests;

import java.util.Map;

final class DomainFields extends RequestFields {

    DomainFields(Map<String, Object> fields) { super(fields); }

    void name(String name) {
        values.put("name", name);
    }

    void region(String region) {
        values.put("region", region);
    }

    void customReturnPath(String customReturnPath) {
        values.put("custom_return_path", customReturnPath);
    }

    void openTracking(boolean openTracking) {
        values.put("open_tracking", openTracking);
    }

    void clickTracking(boolean clickTracking) {
        values.put("click_tracking", clickTracking);
    }

    void customTracking(boolean customTracking) {
        values.put("custom_tracking", customTracking);
    }

    void trackingSubdomain(String trackingSubdomain) {
        values.put("tracking_subdomain", trackingSubdomain);
    }

    void tls(String tls) {
        values.put("tls", tls);
    }

    void receiving(boolean enabled) {
        putEntry("capabilities", "receiving", enabled ? "enabled" : "disabled");
    }
}

package com.senddart;

import java.util.List;
import java.util.Map;

final class ResponsePath {
    private ResponsePath() {}

    static Object get(Object cur, String path) {
        if (path == null || path.isEmpty()) return cur;
        for (String seg : path.split("\\.")) {
            if (cur instanceof Map) {
                cur = ((Map<?, ?>) cur).get(seg);
            } else if (cur instanceof List) {
                try {
                    int idx = Integer.parseInt(seg);
                    List<?> l = (List<?>) cur;
                    cur = (idx >= 0 && idx < l.size()) ? l.get(idx) : null;
                } catch (NumberFormatException e) {
                    return null;
                }
            } else {
                return null;
            }
            if (cur == null) return null;
        }
        return cur;
    }
}

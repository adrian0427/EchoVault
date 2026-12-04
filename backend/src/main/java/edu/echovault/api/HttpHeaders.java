package edu.echovault.api;

import java.util.List;
import java.util.Map;

/** Rejects ambiguity while allowing API Gateway's matching single/multi-value copies. */
final class HttpHeaders {
    private HttpHeaders() { }

    static String singleValue(Map<String, String> headers, Map<String, List<String>> multi, String name) {
        String single = null;
        int singleCount = 0;
        if (headers != null) {
            for (var entry : headers.entrySet()) {
                if (name.equalsIgnoreCase(entry.getKey())) {
                    singleCount++;
                    single = entry.getValue();
                    if (single == null) throw invalidHeader();
                }
            }
        }
        String multiple = null;
        int multiCount = 0;
        if (multi != null) {
            for (var entry : multi.entrySet()) {
                if (name.equalsIgnoreCase(entry.getKey())) {
                    multiCount++;
                    var values = entry.getValue();
                    if (values == null || values.size() != 1 || values.getFirst() == null) {
                        throw invalidHeader();
                    }
                    multiple = values.getFirst();
                }
            }
        }
        if (singleCount > 1 || multiCount > 1 || (single == null && multiple == null)
                || (single != null && multiple != null && !single.equals(multiple))) {
            throw invalidHeader();
        }
        String value = single != null ? single : multiple;
        if (value.isBlank()) throw invalidHeader();
        return value;
    }

    private static IllegalArgumentException invalidHeader() {
        return new IllegalArgumentException("Required header is missing, invalid, or ambiguous");
    }
}

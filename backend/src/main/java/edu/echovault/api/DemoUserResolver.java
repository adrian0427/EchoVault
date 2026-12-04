package edu.echovault.api;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Demonstration selector only: callers can impersonate either allowed demo user. */
public final class DemoUserResolver {
    private static final Set<String> USERS = Set.of("user1", "user2");

    public String resolve(Map<String, String> headers, Map<String, List<String>> multiValueHeaders) {
        String user = HttpHeaders.singleValue(headers, multiValueHeaders, "X-Demo-User");
        if (!USERS.contains(user)) {
            throw new IllegalArgumentException("X-Demo-User must select user1 or user2");
        }
        return user;
    }
}

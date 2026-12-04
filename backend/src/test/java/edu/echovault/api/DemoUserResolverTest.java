package edu.echovault.api;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DemoUserResolverTest {
    private final DemoUserResolver resolver = new DemoUserResolver();

    @ParameterizedTest
    @ValueSource(strings = {"X-Demo-User", "x-demo-user", "X-DEMO-USER", "x-DeMo-uSeR"})
    void acceptsCaseInsensitiveNames(String name) {
        assertEquals("user1", resolver.resolve(Map.of(name, "user1"), null));
    }

    @Test
    void acceptsMultiValueMapOnlyAndMatchingGatewayCopies() {
        assertEquals("user2", resolver.resolve(null, Map.of("x-demo-user", List.of("user2"))));
        assertEquals("user1", resolver.resolve(Map.of("X-Demo-User", "user1"),
                Map.of("x-demo-user", List.of("user1"))));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "user3", "USER1", "user1,user2", " user1 "})
    void rejectsInvalidValues(String value) {
        assertThrows(IllegalArgumentException.class,
                () -> resolver.resolve(Collections.singletonMap("X-Demo-User", value), null));
    }

    @Test
    void rejectsMissingHeaderMapsOrMissingName() {
        assertThrows(IllegalArgumentException.class, () -> resolver.resolve(null, null));
        assertThrows(IllegalArgumentException.class, () -> resolver.resolve(Map.of(), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> resolver.resolve(Map.of("Other", "user1"), null));
    }

    @Test
    void rejectsCaseVariantDuplicateNamesEvenWithMatchingValues() {
        assertThrows(IllegalArgumentException.class,
                () -> resolver.resolve(Map.of("X-Demo-User", "user1", "x-demo-user", "user1"), null));
        assertThrows(IllegalArgumentException.class,
                () -> resolver.resolve(null, Map.of("X-Demo-User", List.of("user1"), "x-demo-user", List.of("user1"))));
    }

    @Test
    void rejectsConflictingGatewayCopies() {
        assertThrows(IllegalArgumentException.class, () -> resolver.resolve(Map.of("X-Demo-User", "user1"),
                Map.of("X-Demo-User", List.of("user2"))));
    }

    @Test
    void rejectsMultipleValuesEvenWhenIdentical() {
        assertThrows(IllegalArgumentException.class,
                () -> resolver.resolve(null, Map.of("X-Demo-User", List.of("user1", "user2"))));
        assertThrows(IllegalArgumentException.class,
                () -> resolver.resolve(null, Map.of("X-Demo-User", List.of("user1", "user1"))));
    }

    @Test
    void rejectsEmptyOrNullMultiValuesEvenWithValidSingleCopy() {
        assertThrows(IllegalArgumentException.class, () -> resolver.resolve(Map.of("X-Demo-User", "user1"),
                Map.of("X-Demo-User", List.of())));
        assertThrows(IllegalArgumentException.class, () -> resolver.resolve(null,
                Collections.singletonMap("X-Demo-User", null)));
        assertThrows(IllegalArgumentException.class, () -> resolver.resolve(null,
                Map.of("X-Demo-User", Collections.singletonList(null))));
    }
}

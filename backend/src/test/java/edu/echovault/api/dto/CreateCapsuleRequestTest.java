package edu.echovault.api.dto;

import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CreateCapsuleRequestTest {
    @Test
    void preservesFrontendFieldNamesAndStringTypesWithoutSender() {
        var fields = CreateCapsuleRequest.class.getRecordComponents();
        assertEquals(List.of("title", "message", "recipient", "unlockDateTime"),
                Arrays.stream(fields).map(RecordComponent::getName).toList());
        assertTrue(Arrays.stream(fields).allMatch(field -> field.getType() == String.class));
    }

    @Test
    void excludesPrivateMessageFromRequestDiagnostics() {
        String secret = "PRIVATE_MESSAGE_SENTINEL";
        var request = new CreateCapsuleRequest("Title", secret, "user2", "2030-01-02T12:00:00Z");
        assertEquals(secret, request.message());
        assertFalse(request.toString().contains(secret));
        assertTrue(request.toString().contains("message=<redacted>"));
    }
}

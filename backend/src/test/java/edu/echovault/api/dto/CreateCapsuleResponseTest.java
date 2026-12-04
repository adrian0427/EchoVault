package edu.echovault.api.dto;

import com.fasterxml.jackson.databind.json.JsonMapper;
import edu.echovault.model.CapsuleStatus;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CreateCapsuleResponseTest {
    @Test
    void serializesExactlyTheFrontendFields() throws Exception {
        var response = new CreateCapsuleResponse("id", "Title", "user2", "2030-01-02T12:00:00Z", CapsuleStatus.PENDING);
        var mapper = JsonMapper.builder().build();
        var json = mapper.readTree(mapper.writeValueAsString(response));
        Set<String> fields = new HashSet<>();
        json.fieldNames().forEachRemaining(fields::add);
        assertEquals(Set.of("id", "title", "recipient", "unlockDateTime", "status"), fields);
        assertEquals("PENDING", json.get("status").asText());
        assertEquals("CreateCapsuleResponse[id=id, status=PENDING]", response.toString());
    }
}

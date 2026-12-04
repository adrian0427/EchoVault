package edu.echovault.api.dto;

import com.fasterxml.jackson.databind.json.JsonMapper;
import edu.echovault.model.CapsuleStatus;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CapsuleMetadataTest {
    @ParameterizedTest
    @EnumSource(CapsuleStatus.class)
    void exposesExactlyTheAgreedFieldsForEveryStatus(CapsuleStatus status) throws Exception {
        var metadata = new CapsuleMetadata("id", "Title", "user1", "2099-06-15T18:00:00Z", status);
        var mapper = JsonMapper.builder().build();
        var json = mapper.readTree(mapper.writeValueAsString(metadata));
        Set<String> fields = new HashSet<>();
        json.fieldNames().forEachRemaining(fields::add);
        assertEquals(Set.of("id", "title", "sender", "unlockDateTime", "status"), fields);
        assertEquals(status.name(), json.get("status").asText());
        assertEquals("CapsuleMetadata[id=id, status=" + status + "]", metadata.toString());
    }
}

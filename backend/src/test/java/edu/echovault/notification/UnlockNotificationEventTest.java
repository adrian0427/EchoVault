package edu.echovault.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.echovault.storage.StoredUnlockCapsule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class UnlockNotificationEventTest {
    static final String ID="550e8400-e29b-41d4-a716-446655440000";
    static StoredUnlockCapsule stored() {return new StoredUnlockCapsule(ID,"user1","user2","Title",
            "2030-01-01T00:00:00Z","2030-01-01T01:00:00.000000000Z","UNLOCKED","2030-01-01T01:00:30.000000000Z",false);}
    @Test void exactNineFieldSerializationAndStableIdentityFromAuthoritativeSnapshot() throws Exception {
        var event=UnlockNotificationEvent.from(stored());var json=new ObjectMapper().readTree(new ObjectMapper().writeValueAsBytes(event));
        assertEquals(9,json.size());assertEquals(1,json.get("schemaVersion").intValue());assertTrue(json.get("schemaVersion").isInt());
        assertEquals(Set.of("schemaVersion","eventId","eventType","capsuleId","recipientId","senderId","title","unlockDateTime","unlockedAt"),fields(json));
        assertEquals("capsule-unlocked:"+ID,event.eventId());assertEquals("CAPSULE_UNLOCKED",event.eventType());
        assertEquals(ID,event.capsuleId());assertEquals("user1",event.senderId());assertEquals("user2",event.recipientId());
        assertEquals("Title",event.title());assertEquals("2030-01-01T01:00:00Z",event.unlockDateTime());assertEquals("2030-01-01T01:00:30Z",event.unlockedAt());
        assertEquals(event,UnlockNotificationEvent.from(stored()));assertFalse(event.toString().contains("Title"));assertFalse(json.has("message"));
    }
    static Set<String> fields(com.fasterxml.jackson.databind.JsonNode node) {
        var fields=new HashSet<String>();node.fieldNames().forEachRemaining(fields::add);return fields;
    }
    @ParameterizedTest @ValueSource(strings={"schema","id","type","capsule","recipient","sender","title","schedule","actual"})
    void invalidFieldRejectedWithoutValues(String field) {
        var event=UnlockNotificationEvent.from(stored());String secret="PRIVATE_MESSAGE_SENTINEL";
        var failure=assertThrows(PublicationException.class,()->new UnlockNotificationEvent(field.equals("schema")?2:1,
                field.equals("id")?secret:event.eventId(),field.equals("type")?secret:event.eventType(),field.equals("capsule")?secret:ID,
                field.equals("recipient")?secret:"user2",field.equals("sender")?secret:"user1",field.equals("title")?" ":"Title",
                field.equals("schedule")?secret:event.unlockDateTime(),field.equals("actual")?secret:event.unlockedAt()));
        assertEquals(PublicationException.Reason.INVALID_EVENT,failure.reason());assertNull(failure.getCause());assertFalse(failure.toString().contains(secret));
    }
    @ParameterizedTest @ValueSource(strings={"2030-01-01T00:00:00Z","2030-01-01T02:00:30+01:00","+10000-01-01T00:00:00Z",""})
    void inconsistentOrNonUtcActualRejected(String actual) {
        assertThrows(PublicationException.class,()->new UnlockNotificationEvent(1,"capsule-unlocked:"+ID,"CAPSULE_UNLOCKED",ID,"user2","user1","Title","2030-01-01T01:00:00Z",actual));
    }
    @Test void nullMetadataAndUnconfirmedStateRejected() {
        assertThrows(PublicationException.class,()->UnlockNotificationEvent.from(null));
        var s=stored();for(String status:new String[]{"LOCKED","PENDING",null})
            assertThrows(PublicationException.class,()->UnlockNotificationEvent.from(new StoredUnlockCapsule(ID,"user1","user2","Title",s.createdAt(),s.unlockDateTime(),status,s.unlockedAt(),false)));
        assertThrows(PublicationException.class,()->new UnlockNotificationEvent(1,"capsule-unlocked:"+ID,"CAPSULE_UNLOCKED",ID,"user2","user1",null,s.unlockDateTime(),s.unlockedAt()));
    }
}

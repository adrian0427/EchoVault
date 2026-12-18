package edu.echovault.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class NotificationContractValidationTest {
    private static final ObjectMapper JSON=new ObjectMapper();
    static ObjectNode valid() {
        return JSON.valueToTree(new UnlockNotificationEvent(1,"capsule-unlocked:550e8400-e29b-41d4-a716-446655440000","CAPSULE_UNLOCKED",
                "550e8400-e29b-41d4-a716-446655440000","user2","user1","Title","2030-01-01T00:00:00Z","2030-01-01T00:00:01Z"));
    }
    static void reject(ObjectNode node) {
        var error=assertThrows(IllegalArgumentException.class,()->NotificationEventParser.parse(node.toString()));
        assertNull(error.getCause());assertFalse(error.toString().contains("PRIVATE_MESSAGE_SENTINEL"));
    }
    @Test void selfAddressedCapsuleIsValid() {
        var node=valid();node.put("recipientId","user1");assertEquals("user1",NotificationEventParser.parse(node.toString()).recipientId());
    }
    @ParameterizedTest @ValueSource(strings={"capsule-1","550E8400-E29B-41D4-A716-446655440000","1-1-1-1-1",""})
    void badCapsuleIdentifiersRejected(String id) {var n=valid();n.put("capsuleId",id);n.put("eventId","capsule-unlocked:"+id);reject(n);}
    @ParameterizedTest @ValueSource(strings={"schemaVersion","eventId","eventType","capsuleId","recipientId","senderId","title","unlockDateTime","unlockedAt"})
    void everyFieldRequiredAndNonNull(String field) {var n=valid();n.remove(field);reject(n);n=valid();n.putNull(field);reject(n);}
    @ParameterizedTest @ValueSource(strings={"1.0","1.5","\"1\"","true","[]","{}","2","0","2147483648"})
    void schemaTypeAndVersionStrict(String version) {
        String body=valid().toString().replace("\"schemaVersion\":1","\"schemaVersion\":"+version);
        assertThrows(IllegalArgumentException.class,()->NotificationEventParser.parse(body));
    }
    @ParameterizedTest @ValueSource(strings={"eventId","eventType","capsuleId","recipientId","senderId","title","unlockDateTime","unlockedAt"})
    void textFieldsDoNotAcceptCoercion(String field) {var n=valid();n.put(field,1);reject(n);n.put(field,true);reject(n);}
    @ParameterizedTest @ValueSource(strings={"PRIVATE_MESSAGE_SENTINEL","2030-01-01T01:00:00+01:00","+10000-01-01T00:00:00Z","-0001-01-01T00:00:00Z","2030-13-01T00:00:00Z"})
    void invalidUtcTimestampRejected(String value) {for(String field:new String[]{"unlockDateTime","unlockedAt"}){var n=valid();n.put(field,value);reject(n);}}
    @Test void actualCannotPrecedeScheduled() {var n=valid();n.put("unlockedAt","2029-12-31T23:59:59Z");reject(n);}
    @Test void titleBoundaryUsesJavaCharacters() {
        var n=valid();n.put("title","x".repeat(200));assertDoesNotThrow(()->NotificationEventParser.parse(n.toString()));
        n.put("title","x".repeat(201));reject(n);n.put("title"," ");reject(n);
    }
    @Test void fourDigitUtcYearBoundariesAccepted() {
        var n=valid();n.put("unlockDateTime","0000-01-01T00:00:00Z");n.put("unlockedAt","9999-12-31T23:59:59.999999999Z");
        assertDoesNotThrow(()->NotificationEventParser.parse(n.toString()));
    }
    @Test void incompatibleMetadataRejected() {for(String field:new String[]{"eventId","eventType","recipientId","senderId"}){var n=valid();n.put(field,"PRIVATE_MESSAGE_SENTINEL");reject(n);}}
    @Test void extraPrivateFieldDuplicateKeyAndTrailingJsonRejected() {
        var n=valid();n.put("message","PRIVATE_MESSAGE_SENTINEL");reject(n);
        String body=valid().toString();assertThrows(IllegalArgumentException.class,()->NotificationEventParser.parse(body.substring(0,body.length()-1)+",\"schemaVersion\":1}"));
        assertThrows(IllegalArgumentException.class,()->NotificationEventParser.parse(body+" {}"));
        assertEquals("CapsuleUnlockedEvent[redacted]",NotificationEventParser.parse(body).toString());
    }
}

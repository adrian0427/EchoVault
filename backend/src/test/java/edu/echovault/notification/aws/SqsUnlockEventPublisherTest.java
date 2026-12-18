package edu.echovault.notification.aws;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.echovault.notification.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.*;
import software.amazon.awssdk.core.exception.SdkClientException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SqsUnlockEventPublisherTest {
    static final String URL="https://sqs.us-east-2.amazonaws.com/123456789012/unlock-events",SECRET="PRIVATE_MESSAGE_SENTINEL";
    final SqsClient client=mock(SqsClient.class);
    final SqsUnlockEventPublisher publisher=new SqsUnlockEventPublisher(client,URL);
    static UnlockNotificationEvent event() {String id="550e8400-e29b-41d4-a716-446655440000";
        return new UnlockNotificationEvent(1,"capsule-unlocked:"+id,"CAPSULE_UNLOCKED",id,"user2","user1","Title","2030-01-01T01:00:00Z","2030-01-01T01:00:30Z");}
    @Test void sendsExactBodyToStandardQueueWithoutFifoOrAttributes() throws Exception {
        when(client.sendMessage(any(SendMessageRequest.class))).thenReturn(SendMessageResponse.builder().messageId("accepted-id").build());
        publisher.publish(event());publisher.publish(event());
        var c=org.mockito.ArgumentCaptor.forClass(SendMessageRequest.class);verify(client,times(2)).sendMessage(c.capture());
        assertEquals(c.getAllValues().get(0),c.getAllValues().get(1));var request=c.getValue();
        assertEquals(URL,request.queueUrl());assertNull(request.messageGroupId());assertNull(request.messageDeduplicationId());
        assertTrue(request.messageAttributes().isEmpty());assertTrue(request.messageSystemAttributes().isEmpty());
        assertEquals(new ObjectMapper().valueToTree(event()),new ObjectMapper().readTree(request.messageBody()));verifyNoMoreInteractions(client);
    }
    @ParameterizedTest @NullAndEmptySource @ValueSource(strings={" ","http://host/123456789012/events","https://host/123456789012/events.fifo","https://user:password@host/123456789012/events","https://host/123456789012/events?secret=yes"})
    void badConfigurationRejectedWithoutRawUrl(String url) {
        var failure=assertThrows(IllegalArgumentException.class,()->new SqsUnlockEventPublisher(client,url));
        assertEquals("A standard unlock-events queue URL is required.",failure.getMessage());assertNull(failure.getCause());verifyNoInteractions(client);
    }
    @ParameterizedTest @ValueSource(ints={400,403,404})
    void confirmedSingleAttemptRejectionIsDependencyFailure(int status) {
        var failure=SqsException.builder().statusCode(status).message(SECRET).numAttempts(1).build();
        when(client.sendMessage(any(SendMessageRequest.class))).thenThrow(failure);safeFailure(PublicationException.Reason.DEPENDENCY_FAILURE);
    }
    @ParameterizedTest @ValueSource(ints={408,429,500,503})
    void timeoutThrottlingAndServerFailuresAreUnknown(int status) {
        when(client.sendMessage(any(SendMessageRequest.class))).thenThrow(SqsException.builder().statusCode(status).message(SECRET).numAttempts(1).build());
        safeFailure(PublicationException.Reason.OUTCOME_UNKNOWN);
    }
    @Test void finalRejectionAfterRetryIsUnknown() {
        when(client.sendMessage(any(SendMessageRequest.class))).thenThrow(SqsException.builder().statusCode(403).message(SECRET).numAttempts(2).build());safeFailure(PublicationException.Reason.OUTCOME_UNKNOWN);
    }
    @Test void sdkTransportFailureIsUnknown() {when(client.sendMessage(any(SendMessageRequest.class))).thenThrow(SdkClientException.create(SECRET));safeFailure(PublicationException.Reason.OUTCOME_UNKNOWN);}
    @Test void missingAcceptanceReceiptIsUnknown() {when(client.sendMessage(any(SendMessageRequest.class))).thenReturn(SendMessageResponse.builder().build());safeFailure(PublicationException.Reason.OUTCOME_UNKNOWN);}
    @Test void nullEventNeverCallsSdk() {assertThrows(PublicationException.class,()->publisher.publish(null));verifyNoInteractions(client);}
    void safeFailure(PublicationException.Reason reason) {
        var failure=assertThrows(PublicationException.class,()->publisher.publish(event()));assertEquals(reason,failure.reason());
        assertNull(failure.getCause());assertFalse(failure.toString().contains(SECRET));verify(client).sendMessage(any(SendMessageRequest.class));verifyNoMoreInteractions(client);
    }
}

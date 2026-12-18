package edu.echovault.notification.aws;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.echovault.notification.*;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;
import software.amazon.awssdk.services.sqs.model.SqsException;
import java.net.URI;
import java.util.Objects;
import static edu.echovault.notification.PublicationException.Reason.*;

/** Standard-queue SendMessage only. No custom retry, FIFO fields, event-body logging or client ownership. */
public final class SqsUnlockEventPublisher implements UnlockEventPublisher {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final SqsClient client;
    private final String queueUrl;
    public SqsUnlockEventPublisher(SqsClient client, String queueUrl) {
        validateQueueUrl(queueUrl);
        this.client = Objects.requireNonNull(client);
        this.queueUrl = queueUrl;
    }
    public static void validateQueueUrl(String queueUrl) {
        try {
            URI uri = URI.create(queueUrl == null ? "" : queueUrl);
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                    || uri.getQuery() != null || uri.getFragment() != null || uri.getPort() != -1
                    || !uri.getPath().matches("/[0-9]{12}/[A-Za-z0-9_-]{1,80}")) throw new IllegalArgumentException();
        } catch (IllegalArgumentException failure) { throw new IllegalArgumentException("A standard unlock-events queue URL is required."); }
    }
    @Override public void publish(UnlockNotificationEvent event) {
        if (event == null) throw new PublicationException(INVALID_EVENT);
        String body;
        try { body = JSON.writeValueAsString(event); }
        catch (JsonProcessingException failure) { throw new PublicationException(INVALID_EVENT); }
        try {
            var response = client.sendMessage(SendMessageRequest.builder().queueUrl(queueUrl).messageBody(body).build());
            if (response == null || response.messageId() == null || response.messageId().isBlank())
                throw new PublicationException(OUTCOME_UNKNOWN);
        } catch (SqsException failure) {
            // A final 4xx is not definitive if a prior SDK attempt may have been accepted.
            boolean rejected = failure.statusCode() >= 400 && failure.statusCode() < 500
                    && !failure.isRetryableException() && failure.statusCode() != 408 && failure.statusCode() != 429
                    && failure.numAttempts() != null && failure.numAttempts() == 1;
            throw new PublicationException(rejected ? DEPENDENCY_FAILURE : OUTCOME_UNKNOWN);
        } catch (SdkException failure) { throw new PublicationException(OUTCOME_UNKNOWN); }
    }
}

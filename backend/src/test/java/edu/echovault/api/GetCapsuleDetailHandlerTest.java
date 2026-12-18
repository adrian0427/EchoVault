package edu.echovault.api;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.LambdaLogger;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import edu.echovault.service.CapsuleDetailService;
import edu.echovault.storage.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import java.time.*;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GetCapsuleDetailHandlerTest {
    static final String ID="550e8400-e29b-41d4-a716-446655440000",SECRET="PRIVATE_MESSAGE_SENTINEL credentials=secret";
    final CapsuleRepository repository=mock(CapsuleRepository.class);
    final Context context=mock(Context.class);
    final LambdaLogger logger=mock(LambdaLogger.class);
    final GetCapsuleDetailHandler handler=new GetCapsuleDetailHandler(new CapsuleDetailService(repository,
            Clock.fixed(Instant.parse("2030-01-01T01:00:00Z"),ZoneOffset.UTC)),new DemoUserResolver(),new ApiResponses("http://localhost:5173"));
    APIGatewayProxyRequestEvent event() { return new APIGatewayProxyRequestEvent().withHeaders(Map.of("X-Demo-User","user2"))
            .withPathParameters(Map.of("capsuleId",ID)); }
    StoredCapsuleDetail stored(String status,String recipient,String actual) {
        return new StoredCapsuleDetail(ID,recipient,"user1","Title",SECRET,"2029-01-01T00:00:00Z","2030-01-01T00:00:00Z",status,actual);
    }
    void read(StoredCapsuleDetail value) {when(repository.findDetailById(ID)).thenReturn(Optional.of(value));}
    void error(APIGatewayProxyRequestEvent event,int status,String code) throws Exception {
        when(context.getLogger()).thenReturn(logger);when(context.getAwsRequestId()).thenReturn("safe-request-id");
        var response=handler.handleRequest(event,context);assertEquals(status,response.getStatusCode());
        var json=JsonSupport.MAPPER.readTree(response.getBody());assertEquals(Set.of("code","message"),fields(json));assertEquals(code,json.get("code").asText());
        assertFalse(response.getBody().contains(SECRET));assertEquals("no-store",response.getHeaders().get("Cache-Control"));
        assertEquals("http://localhost:5173",response.getHeaders().get("Access-Control-Allow-Origin"));
        var captor=org.mockito.ArgumentCaptor.forClass(String.class);verify(logger,atMostOnce()).log(captor.capture());
        for(String line:captor.getAllValues())assertFalse(line.contains(SECRET));
    }
    static Set<String> fields(com.fasterxml.jackson.databind.JsonNode json) {var keys=new HashSet<String>();json.fieldNames().forEachRemaining(keys::add);return keys;}
    @Test void serializesExactlySevenPublicFieldsAndNeverEchoesOverrides() throws Exception {
        read(stored("UNLOCKED","user2","2030-01-01T00:00:30Z"));
        var request=event().withQueryStringParameters(Map.of("recipient","user1","capsuleId","wrong")).withBody(SECRET);
        var response=handler.handleRequest(request,context);assertEquals(200,response.getStatusCode());
        var json=JsonSupport.MAPPER.readTree(response.getBody());assertEquals(Set.of("id","title","message","sender","unlockDateTime","unlockedAt","status"),fields(json));
        assertEquals(ID,json.get("id").asText());assertEquals(SECRET,json.get("message").asText());assertEquals("user1",json.get("sender").asText());
        assertEquals("UNLOCKED",json.get("status").asText());assertEquals("2030-01-01T00:00:30Z",json.get("unlockedAt").asText());
        assertEquals("no-store",response.getHeaders().get("Cache-Control"));assertEquals("GET,POST,OPTIONS",response.getHeaders().get("Access-Control-Allow-Methods"));
        assertEquals("Content-Type,X-Demo-User",response.getHeaders().get("Access-Control-Allow-Headers"));assertFalse(response.getIsBase64Encoded());
        verifyNoInteractions(context,logger);verify(repository).findDetailById(ID);verifyNoMoreInteractions(repository);
    }
    @Test void unauthorizedAndAbsentHaveByteIdentical404Bodies() throws Exception {
        when(repository.findDetailById(ID)).thenReturn(Optional.empty());var missing=handler.handleRequest(event(),null);
        read(stored("PRIVATE_BAD_STATUS","user1",null));var other=handler.handleRequest(event(),null);
        assertEquals(404,other.getStatusCode());assertEquals(missing.getBody(),other.getBody());assertEquals(missing.getHeaders(),other.getHeaders());
        error(event(),404,"CAPSULE_NOT_FOUND");
    }
    @ParameterizedTest @ValueSource(strings={"PENDING","LOCKED"})
    void lockedNeverExposesMessageEvenAfterScheduledTime(String status) throws Exception {read(stored(status,"user2",null));error(event(),403,"CAPSULE_LOCKED");}
    @Test void missingActualUnlockTimeIsInternalErrorWithoutMessage() throws Exception {read(stored("UNLOCKED","user2",null));error(event(),500,"INTERNAL_ERROR");}
    @ParameterizedTest @NullAndEmptySource @ValueSource(strings={" ","not-a-uuid","550E8400-E29B-41D4-A716-446655440000","1-1-1-1-1"})
    void invalidIdsHaveSpecificContractAndNoStorageCalls(String id) throws Exception {
        var request=event().withPathParameters(Collections.singletonMap("capsuleId",id));error(request,400,"INVALID_CAPSULE_ID");verifyNoInteractions(repository);
    }
    @Test void missingPathMapIsInvalidId() throws Exception {error(event().withPathParameters(null),400,"INVALID_CAPSULE_ID");verifyNoInteractions(repository);}
    static Stream<Arguments> invalidHeaders() {
        return Stream.of(Arguments.of((Object)null),Arguments.of(Map.of()),Arguments.of(Map.of("X-Demo-User","")),
                Arguments.of(Map.of("X-Demo-User","user3")),Arguments.of(Map.of("X-Demo-User","user1,user2")),
                Arguments.of(Map.of("X-Demo-User","user2","x-demo-user","user1")));
    }
    @ParameterizedTest @MethodSource("invalidHeaders")
    void invalidHeaderContract(Map<String,String> headers) throws Exception {error(event().withHeaders(headers),400,"INVALID_DEMO_USER");verifyNoInteractions(repository);}
    @Test void nullEventFailsUserSelection() throws Exception {error(null,400,"INVALID_DEMO_USER");verifyNoInteractions(repository);}
    @ParameterizedTest @ValueSource(strings={"user1","user2"})
    void duplicateMultiValueHeaderIsAmbiguousEvenWhenIdentical(String second) throws Exception {
        error(event().withMultiValueHeaders(Map.of("X-Demo-User",List.of("user2",second))),400,"INVALID_DEMO_USER");verifyNoInteractions(repository);
    }
    @Test void mismatchedSingleAndMultiValueHeaderIsRejected() throws Exception {
        error(event().withMultiValueHeaders(Map.of("X-Demo-User",List.of("user1"))),400,"INVALID_DEMO_USER");verifyNoInteractions(repository);
    }
    @Test void matchingCaseInsensitiveSingleAndMultiValueHeadersAreAccepted() {
        read(stored("UNLOCKED","user2","2030-01-01T00:00:00Z"));assertEquals(200,handler.handleRequest(event().withHeaders(Map.of("x-demo-user","user2"))
                .withMultiValueHeaders(Map.of("X-DEMO-USER",List.of("user2"))),null).getStatusCode());
    }
    @Test void dependencyFailuresAndUnsafeDiagnosticsStayPrivate() throws Exception {
        when(repository.findDetailById(ID)).thenThrow(new CapsuleStorageException(CapsuleStorageException.Reason.DEPENDENCY_FAILURE,SECRET,new RuntimeException(SECRET)));
        error(event(),503,"STORAGE_UNAVAILABLE");
    }
    @Test void unexpectedFailureStaysPrivate() throws Exception {
        when(repository.findDetailById(ID)).thenThrow(new IllegalStateException(SECRET));error(event(),500,"INTERNAL_ERROR");verifyNoInteractions(logger);
    }
    @Test void initializationFailureStaysPrivate() throws Exception {
        var broken=new GetCapsuleDetailHandler(()->{throw new IllegalStateException(SECRET);},new DemoUserResolver(),new ApiResponses("http://localhost:5173"));
        var result=broken.handleRequest(event(),context);assertEquals(500,result.getStatusCode());assertFalse(result.getBody().contains(SECRET));verifyNoInteractions(context,logger,repository);
    }
    @Test void loggerFailureDoesNotChangeSafeStorageResponse() throws Exception {
        when(repository.findDetailById(ID)).thenThrow(new CapsuleStorageException(CapsuleStorageException.Reason.INVALID_RECORD,SECRET));
        when(context.getLogger()).thenReturn(logger);doThrow(new IllegalStateException(SECRET)).when(logger).log(anyString());
        error(event(),500,"INTERNAL_ERROR");
    }

    @Test void invalidPathNeverInitializesProductionDependencies() {
        var lazy = new GetCapsuleDetailHandler(() -> { throw new AssertionError("Must remain lazy"); },
                new DemoUserResolver(), new ApiResponses("http://localhost:5173"));
        assertEquals(400, lazy.handleRequest(event().withPathParameters(null), null).getStatusCode());
    }
    @Test void futureScheduledUnlockedRecordReturns403() throws Exception {
        read(new StoredCapsuleDetail(ID,"user2","user1","Title",SECRET,"2029-01-01T00:00:00Z",
                "2030-01-01T02:00:00Z","UNLOCKED","2030-01-01T02:00:30Z"));
        error(event(),403,"CAPSULE_LOCKED");
    }
    @Test void malformedActualMetadataNeverReachesResponseOrDiagnostics() throws Exception {
        read(stored("UNLOCKED","user2",SECRET));error(event(),500,"INTERNAL_ERROR");
    }
    @Test void invalidUserNeverInitializesDependenciesEvenForValidPath() {
        var lazy = new GetCapsuleDetailHandler(() -> { throw new AssertionError("Must remain lazy"); },
                new DemoUserResolver(), new ApiResponses("http://localhost:5173"));
        assertEquals(400, lazy.handleRequest(event().withHeaders(null), null).getStatusCode());
    }
}

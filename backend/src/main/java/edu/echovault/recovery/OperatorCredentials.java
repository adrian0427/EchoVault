package edu.echovault.recovery;

import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.auth.credentials.*;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

/** Uses the selected CLI profile/login cache without persisting or printing temporary credentials. */
final class OperatorCredentials {
    private OperatorCredentials() { }
    static StaticCredentialsProvider load(String profile, String region) {
        Process process = null;
        try {
            process = new ProcessBuilder("aws", "configure", "export-credentials", "--profile", profile,
                    "--region", region, "--format", "process", "--cli-connect-timeout", "3", "--cli-read-timeout", "5")
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            if (!process.waitFor(10, TimeUnit.SECONDS) || process.exitValue() != 0) throw new IllegalStateException();
            byte[] bytes = process.getInputStream().readNBytes(65537);
            if (bytes.length > 65536) throw new IllegalStateException();
            return parse(bytes);
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Operator authentication unavailable.");
        } catch (Exception failure) {
            throw new IllegalStateException("Operator authentication unavailable.");
        } finally {
            if (process != null) {
                process.destroyForcibly();
                try { process.getInputStream().close(); process.getErrorStream().close(); process.getOutputStream().close(); }
                catch (java.io.IOException ignored) { }
            }
        }
    }

    static StaticCredentialsProvider parse(byte[] bytes) {
        try {
            var node = new ObjectMapper().readTree(bytes);
            if (node == null || !node.isObject() || !node.path("Version").isInt()
                    || node.path("Version").intValue() != 1) throw new IllegalStateException();
            String access = text(node, "AccessKeyId"), secret = text(node, "SecretAccessKey");
            if (node.has("Expiration") && !Instant.parse(text(node, "Expiration")).isAfter(Instant.now()))
                throw new IllegalStateException();
            AwsCredentials credentials = node.has("SessionToken")
                    ? AwsSessionCredentials.create(access, secret, text(node, "SessionToken"))
                    : AwsBasicCredentials.create(access, secret);
            return StaticCredentialsProvider.create(credentials);
        } catch (Exception failure) {
            throw new IllegalStateException("Operator authentication unavailable.");
        }
    }
    private static String text(com.fasterxml.jackson.databind.JsonNode node, String field) {
        if (!node.path(field).isTextual() || node.path(field).textValue().isBlank()) throw new IllegalStateException();
        return node.path(field).textValue();
    }
}

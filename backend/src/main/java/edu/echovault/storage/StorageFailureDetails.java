package edu.echovault.storage;

/** Value-free diagnostic metadata; never retains an SDK exception, message, request, or item. */
public record StorageFailureDetails(String exceptionClass, String rootCauseClass,
                                    String awsErrorCode, Integer httpStatus, String awsRequestId,
                                    boolean sdkRetryable, Boolean serviceRetryable, Integer attempts) { }

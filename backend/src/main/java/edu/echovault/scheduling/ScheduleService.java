package edu.echovault.scheduling;

/** Scheduling boundary independent of AWS, HTTP, persistence, and private capsule content. */
public interface ScheduleService {
    /**
     * Confirms that the capsule's schedule exists with the expected configuration.
     * Implementations must use deterministic identification and support idempotent
     * repetition: an equivalent existing schedule is success, an incompatible one is not.
     * Successful return does not mean the target was invoked, the capsule was unlocked,
     * or any database status changed. Implementations must not silently ignore failures.
     *
     * @throws ScheduleException with INVALID_REQUEST for null or ineligible requests,
     *         DEPENDENCY_FAILURE for confirmed dependency rejection/failure, CONFLICT
     *         for an incompatible existing schedule, or OUTCOME_UNKNOWN when success
     *         cannot be confirmed or ruled out; reconcile unknown outcomes before retrying
     */
    void schedule(ScheduleRequest request);
}

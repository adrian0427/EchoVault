package edu.echovault;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.fail;

/** Temporary Task #84 probe; never merge into the feature branch or main. */
class CiFailureProbeTest {
    @Test void intentionalCiFailure() {
        fail("Intentional CI verification probe for Task #84");
    }
}

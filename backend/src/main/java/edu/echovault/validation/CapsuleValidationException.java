package edu.echovault.validation;

/** A safe, value-free creation validation error, distinct from internal failures. */
public final class CapsuleValidationException extends IllegalArgumentException {
    public CapsuleValidationException(String message) {
        super(message);
    }
}

package edu.echovault.model;

/** Scheduled creation confirms PENDING-to-LOCKED; unlocking remains a later workflow. */
public enum CapsuleStatus {
    PENDING,
    LOCKED,
    UNLOCKED
}

package com.mytechbytes.starterkit.security.service;

/** Why something about the second step could not be done. */
public class FactorException extends RuntimeException {

    public enum Reason {
        WRONG_CODE, ON_ALREADY, NOT_ON, SETUP_EXPIRED
    }

    private final Reason reason;

    FactorException(Reason reason) {
        super(reason.name(), null, false, false);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}

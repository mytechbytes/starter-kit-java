package com.mytechbytes.starterkit.common.error;

import java.util.Locale;

import org.springframework.http.HttpStatus;

/** Names each kind of refusal. Clients may rely on them; messages are for people and may change. */
public enum ErrorCode {
    BAD_REQUEST,
    VALIDATION_FAILED,
    UNAUTHORIZED,
    INVALID_CREDENTIALS,
    FORBIDDEN,
    CROSS_ORIGIN_REFUSED,
    EMAIL_UNVERIFIED,
    ACCOUNT_DISABLED,
    REGISTRATION_CLOSED,
    INVALID_CODE,
    NOT_FOUND,
    METHOD_NOT_ALLOWED,
    CONFLICT,
    LINK_EXPIRED,
    RATE_LIMITED,
    PLAN_LIMIT,
    REAUTHENTICATION_REQUIRED,
    FEATURE_DISABLED,
    MAINTENANCE,
    VIEW_ONLY,
    SUPPORT_ENDED,
    PROVIDER_UNAVAILABLE,
    CAPTCHA_REQUIRED,
    INTERNAL_ERROR;

    /** The status such a refusal is answered with. */
    public HttpStatus status() {
        return switch (this) {
            case BAD_REQUEST -> HttpStatus.BAD_REQUEST;
            case VALIDATION_FAILED, INVALID_CODE -> HttpStatus.UNPROCESSABLE_ENTITY;
            case UNAUTHORIZED, INVALID_CREDENTIALS, SUPPORT_ENDED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN, CROSS_ORIGIN_REFUSED, EMAIL_UNVERIFIED, ACCOUNT_DISABLED, REGISTRATION_CLOSED,
                    REAUTHENTICATION_REQUIRED, FEATURE_DISABLED, VIEW_ONLY, CAPTCHA_REQUIRED -> HttpStatus.FORBIDDEN;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case METHOD_NOT_ALLOWED -> HttpStatus.METHOD_NOT_ALLOWED;
            case CONFLICT -> HttpStatus.CONFLICT;
            case LINK_EXPIRED -> HttpStatus.GONE;
            case RATE_LIMITED, PLAN_LIMIT -> HttpStatus.TOO_MANY_REQUESTS;
            case MAINTENANCE, PROVIDER_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
            case INTERNAL_ERROR -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
    }

    /** The name on the wire. */
    public String wire() {
        return name().toLowerCase(Locale.ROOT);
    }
}

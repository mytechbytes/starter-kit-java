package com.mytechbytes.starterkit.common.id;

import java.sql.SQLException;
import java.util.Optional;

import org.springframework.dao.DataIntegrityViolationException;

/** Which of the database's rules a write broke, so that a service can say it in words. */
public final class Rows {

    private Rows() {
    }

    public static Optional<String> brokenRule(DataIntegrityViolationException failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof org.hibernate.exception.ConstraintViolationException violation
                    && violation.getConstraintName() != null) {
                return Optional.of(violation.getConstraintName());
            }
            if (cause instanceof org.postgresql.util.PSQLException sql && sql.getServerErrorMessage() != null) {
                return Optional.ofNullable(sql.getServerErrorMessage().getConstraint());
            }
            if (cause instanceof SQLException sql && sql.getNextException() == sql) {
                break;
            }
        }
        return Optional.empty();
    }
}

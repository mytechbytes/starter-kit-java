package com.mytechbytes.starterkit.health.service;

import javax.sql.DataSource;

import org.springframework.stereotype.Component;

@Component
class DatabaseCheck implements HealthCheck {

    private final DataSource data;

    DatabaseCheck(DataSource data) {
        this.data = data;
    }

    @Override
    public String name() {
        return "database";
    }

    @Override
    public void check() throws Exception {
        try (var connection = data.getConnection()) {
            if (!connection.isValid(2)) {
                throw new IllegalStateException("the database does not answer");
            }
        }
    }
}

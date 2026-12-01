package com.mytechbytes.starterkit.health.service;

import javax.sql.DataSource;

import com.mytechbytes.starterkit.database.Migrations;
import org.springframework.stereotype.Component;

/** The database has every migration this version of the program brings. */
@Component
class SchemaCheck implements HealthCheck {

    private final DataSource data;

    SchemaCheck(DataSource data) {
        this.data = data;
    }

    @Override
    public String name() {
        return "schema";
    }

    @Override
    public void check() {
        var waiting = Migrations.pending(data);
        if (waiting > 0) {
            throw new IllegalStateException(waiting + " migrations are not applied: run \"migrate\"");
        }
    }
}

package com.mytechbytes.starterkit.command;

import java.io.PrintStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.function.Function;

import com.mytechbytes.starterkit.config.Settings;
import com.mytechbytes.starterkit.database.Migrations;
import com.mytechbytes.starterkit.database.RuntimeRights;
import org.flywaydb.core.api.MigrationInfo;
import org.postgresql.ds.PGSimpleDataSource;

/** What the program does besides answering requests. None of it starts the application. */
public final class Commands {

    private Commands() {
    }

    /**
     * Brings the database up to date and, if DATABASE_APP_ROLE names the application's account, gives it its rights.
     * With "version", only says where the database is.
     */
    public static int migrate(String[] arguments, Function<String, String> variable, PrintStream out) throws Exception {
        var versionOnly = arguments.length == 1 && arguments[0].equals("version");
        if (!versionOnly && !(arguments.length == 0 || (arguments.length == 1 && arguments[0].equals("up")))) {
            out.println("usage: migrate [up|version]");
            return 2;
        }
        var settings = Settings.load(variable);
        var data = new PGSimpleDataSource();
        data.setUrl(settings.database().jdbcUrl());
        data.setUser(settings.database().user());
        data.setPassword(settings.database().password());

        if (!versionOnly) {
            Migrations.migrate(data);
            var role = variable.apply("DATABASE_APP_ROLE");
            if (role != null && !role.isBlank()) {
                RuntimeRights.grant(data, role.strip());
            }
        }
        for (var part : Migrations.on(data)) {
            MigrationInfo current = part.flyway().info().current();
            out.println(part.label() + " is at migration "
                    + (current == null ? "0" : current.getVersion().getVersion()));
        }
        return 0;
    }

    /** Asks the running server whether it is alive, for containers. */
    public static int healthcheck(Function<String, String> variable, PrintStream out) {
        var address = variable.apply("HTTP_ADDR");
        var port = address == null || address.isBlank() ? "8080" : address.substring(address.lastIndexOf(':') + 1);
        try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build()) {
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/healthz"))
                    .timeout(Duration.ofSeconds(3)).build();
            return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() == 200 ? 0 : 1;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return 1;
        } catch (Exception e) {
            out.println("the server does not answer: " + e.getClass().getSimpleName());
            return 1;
        }
    }
}

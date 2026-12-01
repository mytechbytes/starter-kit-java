package com.mytechbytes.starterkit;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import com.mytechbytes.starterkit.admin.service.Appoint;
import com.mytechbytes.starterkit.command.Commands;
import com.mytechbytes.starterkit.command.Upkeep;
import com.mytechbytes.starterkit.common.crypto.Reencryption;
import com.mytechbytes.starterkit.command.SampleData;
import com.mytechbytes.starterkit.config.Settings;
import com.mytechbytes.starterkit.files.service.FileMoves;
import com.mytechbytes.starterkit.integration.push.PushKeys;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Runs the application.
 *
 * <pre>
 * serve                  answer requests (the default)
 * worker                 send queued messages
 * seed                   add sample accounts (never in production); needs SEED_PASSWORD
 * migrate [up|version]   bring the database up to date, and give DATABASE_APP_ROLE, if set, its rights
 * healthcheck            ask the running server whether it is alive, for containers
 * push-key               make the key browser notifications are sent with
 * </pre>
 */
@SpringBootApplication
public class StarterKitApplication {

    private static final String USAGE = "usage: serve | worker | seed | migrate [up|version] | "
            + "administrator EMAIL [NAME] | reencrypt | copy-files to-bucket|to-folder | healthcheck | push-key";

    private static int seed() {
        var settings = Settings.load(System::getenv);
        var password = System.getenv("SEED_PASSWORD");
        if (settings.production()) {
            System.err.println("error: sample accounts are not made in production");
            return 1;
        }
        if (password == null || password.length() < 8) {
            System.err.println("error: SEED_PASSWORD must be at least 8 characters");
            return 1;
        }
        try (var context = new SpringApplicationBuilder(StarterKitApplication.class).web(WebApplicationType.NONE).run()) {
            var made = context.getBean(SampleData.class).seed(password);
            made.forEach(email -> System.out.println("made " + email));
            if (made.isEmpty()) {
                System.out.println("the sample accounts exist already");
            }
        }
        return 0;
    }

    /** Gives someone every permission. The invitation it may send is delivered by the worker. */
    private static int appoint(String[] arguments) {
        if (arguments.length == 0) {
            System.err.println("usage: administrator EMAIL [NAME]");
            return 2;
        }
        var name = String.join(" ", Arrays.copyOfRange(arguments, 1, arguments.length));
        Settings.load(System::getenv);
        try (var context = new SpringApplicationBuilder(StarterKitApplication.class).web(WebApplicationType.NONE).run()) {
            var done = context.getBean(Appoint.class).administrator(arguments[0], name);
            System.out.println(done == Appoint.Done.INVITED
                    ? "an invitation was sent: the person chooses a password by following it"
                    : "the account is an administrator now");
            return 0;
        } catch (Appoint.Refused e) {
            System.err.println("error: " + e.getMessage());
            return 1;
        }
    }

    /** The application without its web server, for a command that needs the database. */
    private static ConfigurableApplicationContext withoutServing() {
        return new SpringApplicationBuilder(StarterKitApplication.class).web(WebApplicationType.NONE).run();
    }

    private static int reencrypt() {
        Settings.load(System::getenv);
        try (var context = withoutServing()) {
            return Upkeep.reencrypt(List.copyOf(context.getBeansOfType(Reencryption.class).values()), System.out);
        }
    }

    private static int copyFiles(String[] arguments) throws IOException {
        if (!Upkeep.wanted(arguments)) {
            System.err.println("usage: copy-files to-bucket|to-folder");
            return 2;
        }
        Settings.load(System::getenv);
        try (var context = withoutServing()) {
            return Upkeep.copyFiles(arguments, System::getenv, context.getBean(FileMoves.class), System.out);
        }
    }

    public static void main(String[] args) throws Exception {
        var command = args.length == 0 ? "serve" : args[0];
        var rest = args.length == 0 ? args : Arrays.copyOfRange(args, 1, args.length);
        try {
            switch (command) {
                case "serve" -> {
                    // Read here as well, so that a mistake is said plainly, without a start-up failure around it.
                    Settings.load(System::getenv);
                    SpringApplication.run(StarterKitApplication.class);
                }
                case "worker" -> {
                    Settings.load(System::getenv);
                    new SpringApplicationBuilder(StarterKitApplication.class).web(WebApplicationType.NONE)
                            .properties("starterkit.worker=true", "spring.main.keep-alive=true").run();
                }
                case "seed" -> System.exit(seed());
                case "migrate" -> System.exit(Commands.migrate(rest, System::getenv, System.out));
                case "administrator" -> System.exit(appoint(rest));
                case "reencrypt" -> System.exit(reencrypt());
                case "copy-files" -> System.exit(copyFiles(rest));
                case "healthcheck" -> System.exit(Commands.healthcheck(System::getenv, System.out));
                case "push-key" -> System.out.println("WEB_PUSH_PRIVATE_KEY=" + PushKeys.make());
                default -> {
                    System.err.println(USAGE);
                    System.exit(2);
                }
            }
        } catch (Settings.Invalid e) {
            System.err.println("error: " + e.getMessage());
            System.exit(1);
        }
    }
}

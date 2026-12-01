# Working on the Java server

[README.md](README.md) says how to run it. This says how it is put together and how to add to it.

## What it is made of

Java 25, Spring Boot 4 (Security, Data JPA with Hibernate, Redis, Actuator), Flyway, Jackson 3, Maven. PostgreSQL 18
and Redis 8. Tests use Testcontainers and ArchUnit. Few libraries beyond those: Bouncy Castle (password hashing),
libphonenumber, ZXing (QR codes), a WebP reader and WebAuthn4J (passkeys). Object storage, browser push, CAPTCHA,
authenticator codes and mail guards are written with the JDK.

## Where things are

Under `src/main/java/com/mytechbytes/starterkit`, one package for each module:

| Module | Looks after |
|---|---|
| `auth` | Registration, signing in, recovery, invitations to the application |
| `security` | Sessions, tokens, sign-in history, two-step verification, support views |
| `users`, `files` | Accounts, profiles, uploaded pictures |
| `teams`, `rbac` | Teams, members, invitations; roles and permissions |
| `notifications` | Messages by every channel, the queue, templates |
| `admin` | What administrators look at and do across modules; settings |
| `audit`, `features`, `translations`, `search`, `onboarding`, `maintenance`, `announcements` | What their names say |
| `common` | What every module uses; it uses no module |
| `integration` | Outside services, each an interface with its strategies |
| `config`, `database`, `command` | Settings, migrations and rights, the commands |

Inside a module: `controller` → `service` → `repository` → `entity`, with `dto` for what passes between them.
`ArchitectureTest` fails when a layer is skipped, when HTTP reaches a service, or when a module uses another's
entities or repositories. A new module with tables adds its rule there.

Lists that join many modules' tables are native queries in the module that shows them (`admin/repository/AdminLists`,
`search/repository/Lookups`). Every value goes in as a parameter, and every name in the text is fixed in the program.

## Adding an address

1. A controller method with **exactly one** of `@OpenToAll`, `@SignedIn`, `@RequiresPermission(...)` or
   `@RequiresTeamPermission(...)`. One without any answers nobody.
2. Describe it in `src/main/resources/openapi.yaml`; `ContractTest` compares the two. An open address is also listed in
   that test: opening one is a decision.
3. A service that changes something asks again, inside its transaction, whether the caller may still do it.
4. Record the change with `AuditRecorder`, and give the action its words in `ActivityWords`.
5. A team's address that programs may call with an API key also carries `@OpenToKeys`; every other refuses a key.
   Webhook events come from what is recorded: `webhooks/service/WebhookEvents.java` says which actions are told.

A change needs no extra work to be refused during maintenance or while someone views the account: the filters refuse
every changing request but the ones they name.

## Adding a sentence

Add a value to `common/text/Message` and its Hindi to `src/main/resources/i18n/server.hi.json`. `TranslatorTest` fails
without both.

## Adding a table

1. A migration in `src/main/resources/db/core`, or for a [module](../docs/MODULES.md)'s table in
   `src/main/resources/modules/<name>/db` (`V<next>__name.sql`, numbered within that folder). Released migrations are
   not edited. Core tables never refer to a module's.
2. An entity that matches: Hibernate checks it at start and never changes the schema.
3. If rows must never be removed, `COMMENT ON TABLE <name> IS 'kept: …';` in the migration, which
   `database/RuntimeRights.java` reads. Anything else held back from the application gets a line there.
4. If rows are of no use after a while, a `Prunable`; if a column is encrypted, a `Reencryption`.
5. If it holds something about a person, remove it where accounts are erased and add a `PersonalData` section.
6. `CommandsTest` names the newest migration, and `DatabaseRecordTest` records the change
   (`RECORD_DATABASE=1 mvn test -Dtest=DatabaseRecordTest`; read the difference before committing it).

## Adding an outside service

An interface in `integration/<name>`, one class for each way of doing it, and a `@Configuration` that picks one from
the settings (`integration/report` is the smallest example). A new variable goes into `config/Settings`,
`docker-compose.yml`, `compose.production.yml`, `.env.example`, `.env.production.example`, the README table and the
`SMOKE_STACK` and `E2E_STACK` lines of the Makefile.

## Tests

```bash
make test
```

Tests that need the application start it on a real port over real PostgreSQL and Redis containers, shared by the whole
run. Mail, CAPTCHA and identity providers are stood in for. `IntegrationTest`, `Browser` and `Person` are the tools.
Tests share one database, so one that changes a setting or switch puts it back.

```bash
make smoke
make e2e
```

`make smoke` builds the containers and asks a few things through the web server. `make e2e` runs the screens' browser
tests; `make e2e-two` and `make e2e-captcha` run them with two instances and object storage, and with a CAPTCHA.

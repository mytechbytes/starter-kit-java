# Java server

A Spring Boot server for the starter kit's React application.

People can join, sign in by password, mobile code, passkey, Google,
Microsoft or Apple, manage their profile, security and data, work in teams and receive notifications. Administrators
manage accounts, roles, teams, settings, languages and feature flags, help people who cannot sign in, and read the
dashboard and the audit log. They switch maintenance mode, write announcements, view the application as someone without
being able to change anything, and bring back deleted accounts and teams ([SUPPORT.md](../docs/SUPPORT.md) says how
each behaves). Teams make API keys for their programs and webhooks to their own systems
([INTEGRATIONS.md](../docs/INTEGRATIONS.md)). Administrators keep plans, put teams on them, issue invoices, record cash
and refunds; the worker bills each period; teams download their invoices as PDF files, in English or Hindi. With a
Razorpay account teams pay online and can save a card to be charged; plans have free trials and limits, coupons take
something off, a changed plan gives credit, and tax can be India's GST ([BILLING.md](../docs/BILLING.md) says how
billing behaves).

| Guide | For |
|---|---|
| [DEVELOPMENT.md](DEVELOPMENT.md) | How it is put together, and how to add to it |
| [DEPLOYMENT.md](DEPLOYMENT.md) | Running it in production |
| [SECURITY_REVIEW.md](SECURITY_REVIEW.md) | What protects it, what a review found, and what is left to you |

## Run it

Needs Docker. In this folder, or from the top one:

```bash
make up
```

| Address | What |
|---|---|
| http://localhost:5280 | The application |
| http://localhost:8225 | Mailpit: every email and text message sent in development |
| http://localhost:5280/readyz | Whether it can serve |
| http://localhost:5280/api/v1/openapi.yaml | API description |
| http://localhost:9390/metrics | The server's metrics |

It has its own project name, ports, database and cache.

`make up` writes `.env` with random passwords and keys the first time, and adds new variables to an existing one.

## Sample accounts

All use the password in `SEED_PASSWORD` in `.env`. They are never made in production.

| Email | Platform role | Teams, besides their own |
|---|---|---|
| `superadmin@example.com` | Super Administrator | |
| `admin@example.com` | Administrator | |
| `owner@example.com` | User | owns Acme |
| `teamadmin@example.com` | User | Team Admin in Acme |
| `member@example.com` | User | Member in Acme |
| `outsider@example.com` | User | owns Globex |

To run the code on your machine, with Java 25 and Maven:

```bash
make deps
make migrate
make seed
make api
```

and, in a second terminal, to send what is queued:

```bash
make worker
```

## Commands

The program is run as `serve` (the default), `worker`, `seed`, `migrate [up|version]`, `administrator EMAIL [NAME]`,
`reencrypt`, `copy-files to-bucket|to-folder`, `healthcheck` or `push-key`. A server only queues email and text
messages; a `worker` sends them, and tries again after 30 seconds, 2, 10 and 30 minutes. It also tells the holders of a
role whose permissions were changed, and removes old records. [DEPLOYMENT.md](DEPLOYMENT.md) says when to use
`reencrypt` and `copy-files`.

`administrator` gives someone every permission: the first administrator of a new installation, or the way back in. An
address without an account gets an invitation. In containers:

```bash
docker compose run --rm api administrator you@example.com "Your Name"
```

## Tests

```bash
make test
make e2e
```

`make test` needs Docker: the tests start their own PostgreSQL and Redis, and stand in for the mail server and the
sign-in providers. `make e2e` builds a stack of its own and runs the screens' browser tests in Google Chrome; `make
e2e-two` and `make e2e-captcha` run them with two instances and object storage, and with a CAPTCHA. Those stacks are
stopped afterwards, with their data kept; remove them in Docker when you want a clean start. Their counts of sign-in
attempts are kept too, so running every test twice within the hour on one stack is refused: the [Makefile](Makefile)
says how to name another. `make smoke` is a quicker check of a temporary stack. `make hooks` runs the tests before each
commit that changes the server. On GitHub, [java.yml](../.github/workflows/java.yml) runs the tests, the browser tests
and a search for known vulnerabilities.

## Settings

| Variable | Required | Default | Meaning |
|---|---|---|---|
| `APP_ENV` | | `production` | `development`, `test` or `production`. Production requires an `https` origin and sends HSTS |
| `APP_ORIGIN` | yes | | The web application's origin. Changes from other origins are refused |
| `DATABASE_URL` | yes | | `postgres://user:password@host:5432/name` |
| `REDIS_URL` | yes | | `redis://:password@host:6379/0`, or `rediss://` for TLS |
| `AUTH_SECRET` | yes | | At least 32 characters. Signs access tokens and keys the hashes of codes |
| `ENCRYPTION_KEY` | yes | | 64 hexadecimal characters. Protects what is stored encrypted; losing it loses that data |
| `ENCRYPTION_OTHER_KEYS` | | none | Earlier keys, separated by commas, which still open what they protected |
| `SMTP_HOST` | yes | | The mail server |
| `SMTP_PORT` | | `587` | |
| `SMTP_TLS` | | `starttls` | `starttls`, `tls` or, outside production, `none` |
| `SMTP_USERNAME`, `SMTP_PASSWORD` | | none | |
| `MAIL_FROM` | yes | | Such as `Starter Kit <no-reply@example.com>` |
| `SMS_PROVIDER` | | none | `twilio`, `webhook` or, outside production, `mailpit`. Without one, mobile sign-in is not offered |
| `SMS_DEFAULT_COUNTRY` | | `US` | For numbers written without a country code |
| `SMS_ALLOWED_COUNTRIES` | | all | Country codes, separated by commas |
| `TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN`, `TWILIO_FROM` | for `twilio` | | |
| `SMS_WEBHOOK_URL`, `SMS_WEBHOOK_TOKEN` | URL for `webhook` | | `https` in production |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | | none | Offers Google. Set both or neither |
| `MICROSOFT_CLIENT_ID`, `MICROSOFT_CLIENT_SECRET` | | none | Offers Microsoft. Set both or neither |
| `MICROSOFT_TENANT` | | `common` | `common`, `organizations`, `consumers` or a tenant id |
| `APPLE_CLIENT_ID`, `APPLE_TEAM_ID`, `APPLE_KEY_ID`, `APPLE_PRIVATE_KEY` | | none | Offers Apple. Set all or none; the key as Apple's `.p8` file holds it, or in base64 |
| `SEED_PASSWORD` | for `seed` | | At least 8 characters |
| `STORAGE_DRIVER` | | `local` | `local` or `s3`: where uploaded files are kept |
| `STORAGE_PATH` | | `./data/uploads` | The folder, for `local`. In the container image, `/data` |
| `S3_REGION`, `S3_BUCKET`, `S3_ACCESS_KEY_ID`, `S3_SECRET_ACCESS_KEY` | for `s3` | | The keys need leave to get, put and delete objects, and to list the bucket |
| `S3_ENDPOINT` | | Amazon, in the region | For another service; `https` in production |
| `S3_PATH_STYLE` | | `false` | `true` names the bucket in the path rather than the host name |
| `S3_PREFIX` | | none | Folders before every key, such as `production/` |
| `TURNSTILE_SITE_KEY`, `TURNSTILE_SECRET_KEY` | | none | Asks people to show they are people: when joining, and elsewhere after several tries. Set both or neither |
| `TURNSTILE_VERIFY_URL` | | Cloudflare's | For testing; must be left out in production |
| `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET`, `RAZORPAY_WEBHOOK_SECRET` | | none | Offers paying online through Razorpay. Set all or none ([BILLING.md](../docs/BILLING.md)) |
| `RAZORPAY_RECURRING` | | `false` | `true` once Razorpay allows the account to charge saved cards |
| `RAZORPAY_API_URL` | | Razorpay's | For testing; must be left out in production |
| `WEBHOOKS_ALLOW_PRIVATE` | | `false` | For a stand-in while developing: webhooks may go to plain `http` and private addresses. Refused in production |
| `WEB_PUSH_PRIVATE_KEY` | | none | Pushes notifications to browsers. `make push-key` makes one; changing it ends every registration |
| `WEB_PUSH_SUBJECT` | with the key | | `mailto:you@example.com` or an `https` address, shown to push services |
| `WEB_PUSH_ALLOW_PRIVATE` | | `false` | Lets pushes go to a stand-in on your machine; refused in production |
| `HTTP_ADDR` | | `:8080` | Where to listen |
| `METRICS_ADDR` | | none | Where metrics are answered, on a port of their own. Never publish it |
| `LOG_LEVEL` | | `info` | `debug`, `info`, `warn`, `error` |
| `TRUSTED_PROXIES` | | none | Address ranges whose `X-Forwarded-For` is believed |
| `SHUTDOWN_TIMEOUT` | | `15s` | Time allowed for requests in progress when stopping |
| `APP_VERSION` | | none | Named in error reports |
| `ERROR_REPORTING_DSN` | | none | A Sentry-compatible service; `https` in production |
| `OTEL_EXPORTER_OTLP_ENDPOINT` | | none | An OpenTelemetry collector, over HTTP |
| `TRACE_SAMPLE_RATIO` | | `0.1` | The share of requests traced |
| `DATABASE_APP_ROLE` | | none | For `migrate`: the account the application runs as, given its rights and no more |

A mistake stops the start, and every problem is named at once. A provider returns to
`APP_ORIGIN` + `/api/v1/auth/oauth/<google, microsoft or apple>/callback`; register that address with it.

In containers, mail goes to Mailpit unless `.env` sets `SMTP_HOST`; set `SMTP_PORT` and `SMTP_TLS` with it.

Passkeys are offered where `APP_ORIGIN` names a host, such as `localhost` or `app.example.com`, and not an IP address.
A passkey belongs to that host name: changing it leaves the passkeys unusable.

## Database

`migrate` applies the core's files in `src/main/resources/db/core`, then each module's in
`src/main/resources/modules/<name>/db` (Flyway, each set with a history of its own). A server never changes the database
as it starts, and `/readyz` says so while migrations wait.

In production use two accounts. The **owner** runs `migrate` with `DATABASE_APP_ROLE` naming the **application's
account**, which can then read and write rows but not change tables, change or remove audit entries, or write the
migration history. Make that account once:

```sql
CREATE ROLE starterkit_app LOGIN PASSWORD '…' NOSUPERUSER NOCREATEDB NOCREATEROLE;
```

A migration that adds a table which must keep what is in it adds its line to `database/RuntimeRights.java`.

## Not tried

Real mail, text message, sign-in, CAPTCHA, storage, push and payment services have not been tried with this server, nor
has a passkey from a real device. Razorpay is played by a stand-in in the tests: no call has been made to Razorpay
itself, with test keys or any other.

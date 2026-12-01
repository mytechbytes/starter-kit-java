# Starter Kit

A Java and React foundation for SaaS applications: sign-in, profiles, teams, notifications, billing and role-based access.

## What it does

| Included | Not included |
|---|---|
| Joining and signing in by email and password, mobile code, Google, Microsoft and Apple | Payment methods other than cards for automatic charging; per-seat prices |
| Passkeys, two-step verification with recovery codes, forgotten password, sessions and sign-in history | A mobile application (the server can serve one its wording and flags) |
| Profile with picture and custom fields; changing email, mobile number and password; connected accounts | Organizations above teams |
| Data export, deactivating and deleting an account | Tax rules for countries other than India; e-invoicing |
| Teams: creating, switching, logo, settings, archiving, deleting, handing on | |
| Members and invitations by email; roles of a team’s own | |
| Notifications: live bell and centre, choices, message wording for administrators | |
| Billing: plans with limits and free trials, coupons, plan changes with credit notes, invoices with one tax rate or India's GST, cash and online (Razorpay) payments, refunds, PDF invoices | |
| Automatic card charging through Razorpay (off by default; [never tried against Razorpay](docs/BILLING.md#automatic-payment)) | |
| Administration: users, roles and permissions, teams, audit log, settings, dashboard | |
| English and Hindi, with wording and further languages managed by administrators | |
| Light, dark and system themes | |
| Feature flags an administrator switches on and off, for everyone or some teams | |
| Crash screen, error tracking, metrics, traces and alert rules | |
| Help for people locked out; restoring and erasing deleted accounts; restoring deleted teams | |
| Maintenance mode, announcements, viewing the application as a user (read-only), browser notifications | |
| Uploaded files on a disk or in S3-compatible storage; changing the encryption key; several server instances | |
| Permissions, team isolation, audit trail and its export, background email and SMS | |
| Production setup with HTTPS, backups and a security review | |
| One search over people, teams and invoices, showing only what the searcher may open; first-run checklists | |
| Hindi invoice PDFs; automated accessibility checks against WCAG 2.1 AA ([what they cover](docs/ACCESSIBILITY.md)) | |

Email through a Mailtrap sandbox has been tried with the kit, not with this server; **real mail, Google, Microsoft,
Apple, SMS, browser push and payment services have not been tried with it**, and the Hindi wording has not been reviewed
by a native speaker. Before going live, read the [security review](backend-java/SECURITY_REVIEW.md#what-is-left-to-you)
and the [checklist](backend-java/DEPLOYMENT.md#before-going-live).

## Start

Needs Docker.

The server is Java (Spring Boot), in `backend-java/`, which holds everything that builds, runs and checks it. `make`
tasks work from the top folder or from there; `docker compose` commands and the scripts are run in `backend-java/`.

```bash
make up
```

| Address | What |
|---|---|
| http://localhost:5280 | The application |
| http://localhost:8225 | Mailpit: every email and text message sent in development |
| http://localhost:5280/readyz | Whether it can serve |
| http://localhost:9390/metrics | The server's metrics |
| http://localhost:5280/api/v1/openapi.yaml | API description |

`make up` writes `.env` with random passwords and keys the first time, and adds new variables to an existing one.
`make help` lists the other tasks.

## Sample accounts

All use the password in `SEED_PASSWORD` in `.env`. The two administrators land on the dashboard; everyone else lands
on their profile.

| Email | Platform role | Teams |
|---|---|---|
| `superadmin@example.com` | Super Administrator | own |
| `admin@example.com` | Administrator | own |
| `owner@example.com` | User | owns Acme |
| `teamadmin@example.com` | User | Team Admin in Acme |
| `member@example.com` | User | Member in Acme |
| `outsider@example.com` | User | owns Globex |

Everyone also has a personal team. Acme is on the sample Team plan, with an invoice partly paid: sign in as
`owner@example.com` and switch to Acme to see it as a team does, or as an administrator to record the rest.

## Tests

```bash
make test
make e2e
```

`make test` runs the server's tests, which need Docker; `make e2e` runs the browser tests on a stack of its own. The
screens' own tests run with `npm test` in `frontend/`. On GitHub, [java.yml](.github/workflows/java.yml) runs the
server's checks and the browser tests, and [web.yml](.github/workflows/web.yml) the screens'.

## Production

One server with Docker and a domain: [backend-java/DEPLOYMENT.md](backend-java/DEPLOYMENT.md).

## Layout

| Folder | What |
|---|---|
| `backend-java/` | The Java server: code, migrations, OpenAPI document, Compose files, Make targets, settings, scripts |
| `Makefile` | Shortcuts that pass each task to the server's own Makefile |
| `frontend/` | React application |
| `web-design-only/` | The supplied design. Reference only: never changed |
| `docs/` | How the application behaves |

## Documentation

- [The Java server](backend-java/README.md): running it, its commands, tests and settings
- [Working on it](backend-java/DEVELOPMENT.md)
- [Deployment](backend-java/DEPLOYMENT.md)
- [Security review](backend-java/SECURITY_REVIEW.md)
- [Database design](docs/DATABASE_DESIGN.md)
- [Authentication](docs/AUTHENTICATION.md)
- [Authorization](docs/AUTHORIZATION_RBAC.md)
- [Team management](docs/TEAM_MANAGEMENT.md)
- [Notifications](docs/NOTIFICATIONS.md)
- [Billing](docs/BILLING.md)
- [Administration](docs/ADMINISTRATION.md)
- [Languages and themes](docs/LANGUAGES_AND_THEMES.md)
- [Feature flags](docs/FEATURE_FLAGS.md)
- [Support and communication](docs/SUPPORT.md)
- [Accessibility](docs/ACCESSIBILITY.md)
- [API](docs/API_DOCUMENTATION.md)
- [API keys and webhooks](docs/INTEGRATIONS.md)
- [Design mapping](docs/DESIGN_MAPPING.md)
- [Monitoring](docs/MONITORING.md)
- [Modules](docs/MODULES.md): taking an optional part out, or adding one

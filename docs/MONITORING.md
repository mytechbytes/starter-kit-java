# Monitoring

Knowing that something is wrong, and where: a crash screen, error tracking, metrics, traces and alerts.

| What | On by default | Turned on by |
|---|---|---|
| Logs (JSON, on standard output) | Yes | – |
| Health: `/healthz`, `/readyz` (database, cache, file storage), the dashboard | Yes | – |
| Crash screen in the web application | Yes | – |
| Metrics for Prometheus | Yes in the Compose files | `METRICS_ADDR` |
| Error tracking | No | `ERROR_REPORTING_DSN` |
| Traces (OpenTelemetry) | No | `OTEL_EXPORTER_OTLP_ENDPOINT` |

Variables: [ENVIRONMENT_VARIABLES.md](../backend-java/README.md#settings).

## When a screen fails

A screen that cannot be drawn shows a message with **Reload** and a way to the start, instead of a blank page. Inside the
application only the page is replaced: the menu stays. A page file that cannot be fetched, usually because the
application was updated, says so and offers to reload.

## Error tracking

Set `ERROR_REPORTING_DSN` to the DSN of a project in [Sentry](https://sentry.io) or a service that speaks its protocol,
such as GlitchTip, which you can run yourself. Give the server and the worker the same one.

| Reported | Source tag |
|---|---|
| Whatever the server or worker logs at the level of an error, panics included | `server`, `worker` |
| Faults in people's browsers: failed screens, and errors nothing else catches | `browser` |

A report holds the kind of fault, its message, a stack, the pattern of the address or the path of the page, a request
id (find it in the log), the environment and `APP_VERSION`.

**What is left out.** No account, name or caller's address is attached. Before anything leaves, text that looks like an
email address, a phone number in international form, a password in a connection address, a token, a key or what follows
`?` or `#` in an address is replaced. **This is pattern matching: it cannot recognise a person's name, or personal data
in a shape it does not expect.** Treat the error service as holding personal data, and say so in your privacy text.

- A browser sends its faults to this application (`POST /api/v1/errors`), never to the service: no other site is
  contacted, and the DSN stays on the server. At most 5 from one page load, 20 in ten minutes from one caller, 300 a
  minute in all. Anyone can call the address, so treat browser reports as unproven.
- The server sends at most 60 reports a minute from each process, and drops the rest (counted). A service that is down
  slows nothing; a warning is logged.
- Browser stacks point into built files. Uploading source maps to the service is not set up.

## Metrics, traces and alerts

[DEPLOYMENT.md](../backend-java/DEPLOYMENT.md#watching-it) says where the figures are answered and how to read them.
Each process answers them on a port of its own, which has no sign-in: never publish it. No alert rules are shipped.

Set `OTEL_EXPORTER_OTLP_ENDPOINT` to an OpenTelemetry collector over HTTP to have requests traced;
`TRACE_SAMPLE_RATIO` is the share of them, 0.1 by default.

| What | Where (under `backend-java/src/main/java/com/mytechbytes/starterkit`) |
|---|---|
| Error reporting and scrubbing | `integration/report` |
| Metrics, traces, health | `monitoring`, `health` |
| Crash screen, browser reports | `frontend/src/components/app/crash.tsx`, `frontend/src/lib/faults.ts` |
| Tests | `backend-java/src/test/java/com/mytechbytes/starterkit/integration/report`, `backend-java/src/test/java/com/mytechbytes/starterkit/WebTest.java`, `backend-java/src/test/java/com/mytechbytes/starterkit/CommandsTest.java`, `frontend/src/test/crash.test.tsx`, `frontend/e2e/monitoring.spec.ts` |

## Checked, and not

Checked against stand-ins: reports reach a service speaking the protocol, spans reach a collector, and the alert rules
name only figures that exist. **Not tried:** a real Sentry or GlitchTip, a real collector, a running Prometheus, and
`promtool check rules`.

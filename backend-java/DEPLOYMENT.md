# Deploying with the Java server

One server with Docker, using [`compose.production.yml`](compose.production.yml). Commands here are run in
`backend-java/`, where the settings and `backups/` are kept.

## What runs

| Service | Does | Reachable from outside |
|---|---|---|
| `proxy` | Caddy: HTTPS; obtains and renews the certificate | Yes, ports 80 and 443 |
| `web` | nginx: serves the application's files, passes `/api` on | No |
| `api` | Answers requests | No |
| `worker` | Sends email, text, browser and webhook messages, bills periods as they begin, looks after online payments and saved cards, tells role holders of changes, removes old records | No |
| `migrate` | Brings the database up to date, then stops | No |
| `postgres`, `redis` | Data; limits, short-lived steps and sign-in marks | No: on a network with no way out |

The application's containers have a read-only filesystem except for `/tmp` and uploaded files, no capabilities (the
proxy alone may take ports below 1024), no new privileges, and bounded logs. The Java images hold Java and the program:
no shell and no package manager, and nothing runs as root in them.

## You need

- A server with Docker and Compose v2, and `openssl`.
- A domain that points at it, with ports 80 and 443 open.
- An SMTP server that offers STARTTLS or TLS.
- Optional: a Twilio account or SMS webhook; registrations at Google, Microsoft or Apple.

## First installation

1. Make the settings file. The script fills in new passwords and keys, and refuses to touch an existing file.

   ```bash
   ./scripts/init-production-env.sh
   ```

2. In `.env.production` fill in `APP_DOMAIN`, `APP_ORIGIN` and the mail settings. **Keep a copy of the file somewhere
   safe**: without `ENCRYPTION_KEY`, what is stored encrypted (authenticator secrets, waiting messages, browser
   registrations) is lost.

3. Start it. This builds the images, sets up the database and waits until everything answers.

   ```bash
   docker compose --env-file .env.production -f compose.production.yml up --build --detach --wait
   ```

4. Make the first administrator. An invitation is emailed; following it, you choose your password.

   ```bash
   docker compose --env-file .env.production -f compose.production.yml run api administrator you@example.com "Your Name"
   ```

5. Check it. Sign in, open **Security → Login history**, and see that the address shown is your own. A private one, such
   as `172.…`, means rate limits count everyone as one caller: see [Behind a proxy of your
   own](#behind-a-proxy-of-your-own). Then open **Settings → Workspace**.

   ```bash
   curl --fail https://your-domain/readyz
   ```

To take money online, set `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET` and `RAZORPAY_WEBHOOK_SECRET`, give Razorpay's
webhook the address `https://your-domain/api/v1/billing/razorpay/callback`, and set `RAZORPAY_RECURRING=true` only once
Razorpay has enabled recurring payments on the account. [BILLING.md](../docs/BILLING.md) says which events to send.

There are no sample accounts in production: the program refuses to make them. For sign-in providers, register
`https://your-domain/api/v1/auth/oauth/<google, microsoft or apple>/callback` at each, set its variables and start
again.

## Uploaded files in a bucket

Any service that speaks the S3 protocol should do.

1. Make a **private** bucket, and keys that may `GetObject`, `PutObject`, `DeleteObject` and `ListBucket` on it and
   nothing else. Switch on versioning.
2. In `.env.production` set the `S3_` variables ([README](README.md#settings)), but not yet `STORAGE_DRIVER`.
3. Copy the files there while the application runs:

   ```bash
   docker compose --env-file .env.production -f compose.production.yml run api copy-files to-bucket
   ```

4. Set `STORAGE_DRIVER=s3` and run the `up` command of step 3 above.
5. Run the copy again: it brings over what was uploaded in between, and skips the rest.
6. Open a profile with a picture. Keep the volume until you are sure.

The command removes nothing. It names files that are in neither place and then ends with an error. `copy-files
to-folder` goes the other way.

## Several instances

Any number of `api` and `worker` containers may run against one database and one Redis, with files in a bucket or on a
volume they share:

```bash
docker compose --env-file .env.production -f compose.production.yml up --detach --wait --scale api=2 --scale worker=2
```

Sign-ins, limits and live notifications are common to all. A switch of a feature or of maintenance mode, and changed
wording, are read by the others at once, and within 15 seconds if Redis was away just then. Workers share the queue
without sending anything twice. All of this runs on one machine; spreading across machines needs a load balancer and a
database and Redis they can all reach. `make e2e-two` runs the browser tests against two instances.

## Changing the encryption key

Do this if `ENCRYPTION_KEY` may have been seen, or as often as your policy asks. Nobody is signed out.

1. Take a backup, and keep the old key with it: restoring that backup needs it.
2. Make a key: `openssl rand -hex 32`.
3. In `.env.production` add the **new** key to `ENCRYPTION_OTHER_KEYS` and start again (the `up` command). Every server
   and worker can now read what either key protects. With one server and one worker you may go straight to step 4.
4. Swap them: the new key in `ENCRYPTION_KEY`, the old one in `ENCRYPTION_OTHER_KEYS`. Start again.
5. Move what is stored to the new key:

   ```bash
   docker compose --env-file .env.production -f compose.production.yml run api reencrypt
   ```

   It says how many values it moved and names any record that no key opens. It can be run again.
6. When it ends without an error, and at least ten minutes after step 4, empty `ENCRYPTION_OTHER_KEYS` and start again.

## Old records

The worker removes, a minute after it starts and then every hour, what is no longer of use:

| What | Kept |
|---|---|
| Records of codes sent to mobile numbers | 30 days |
| Links: confirm, reset, invitation to the application | 30 days after they ran out |
| Ended sessions, with their keys | 90 days after they ran out |
| Records of messages sent or given up | 90 days |
| Webhook messages sent or given up | 30 days |
| Answered, cancelled or expired team invitations | 180 days |
| Sign-in history | 1 year |
| Notifications; deleted ones | 1 year; 30 days |
| Audit log, consents, invoices, credit notes, payments and online attempts | For good |

Each period is in the module that keeps the records (`…Records.java`). Check them against what your law and your privacy
text promise.

## Updating and going back

Take a backup, get the new version and run the `up` command: `migrate` runs first, and the new `api` starts only if it
succeeds. Migrations are not undone. To go back past a version that added one, restore the backup.

## Backups

```bash
./scripts/backup.sh
```

It saves the database and the uploaded files to `backups/<time>/` while the application runs. **With object storage the
files are not in it.** Copy the folders off the server, and keep `.env.production` apart from them. Redis is not saved.

To put a backup in place of what is there, which **replaces everything**:

```bash
./scripts/restore.sh backups/20260101T000000Z --replace-everything
```

Try a restore on a spare machine before you need one. After restoring because of a break-in, end every session:

```bash
docker compose --env-file .env.production -f compose.production.yml exec postgres psql -U app -d app -c "UPDATE user_sessions SET revoked_at = now(), revoke_reason = 'revoked' WHERE revoked_at IS NULL"
```

## Watching it

| What | Where |
|---|---|
| Is the process alive | `GET /healthz` |
| Can it serve: database, its version, cache, file storage | `GET /readyz`, `503` if not |
| Worker and message queue | Dashboard → System health |
| Logs | `docker compose ... logs`, one JSON object per line; each request has an id, also sent as `X-Request-ID` |

Metrics are answered on port 9090 inside the installation and not published; join a Prometheus of yours to the
`default` network to read them. Requests (`starterkit_http_requests_total`,
`starterkit_http_request_duration_seconds`), messages and faults have names beginning `starterkit_`; the rest use
Spring's own names. No alert rules are shipped. Error tracking and traces are off until named in `.env.production`.

## Behind a proxy of your own

- Set `EXTRA_TRUSTED_PROXY` to its address range, so that rate limits and the audit log see callers' addresses.
- Either let it reach `web` and remove `proxy`, or keep `proxy` and tell Caddy to trust it (`trusted_proxies` in the
  [Caddyfile](deploy/Caddyfile)).
- `/api/v1/notifications/stream` is a long-lived response: switch buffering off for it and allow idle periods.

## On another platform

- Images: `backend-java/` (one program: `serve`, `worker`, `migrate`, `administrator`, `reencrypt`, `copy-files`,
  `healthcheck`, `push-key`) and `frontend/` (nginx; `API_UPSTREAM` says where the API is).
- The screens and `/api` must share one origin.
- Run `migrate` before each new version, as the database's owner, with `DATABASE_APP_ROLE` naming the application's
  account ([README](README.md#database)). The first migration creates the `pg_trgm` extension.
- Use `sslmode=verify-full` and `rediss://` where the database or cache is across a network.

## Before going live

- [ ] Replace the terms and privacy pages, which are placeholders, and set their versions in the workspace settings.
- [ ] Have the Hindi wording reviewed by a native speaker, or switch Hindi off under Languages.
- [ ] Send a real sign-up, password reset and invitation through your mail service; set SPF, DKIM and DMARC.
- [ ] Sign in once with each provider and SMS service you configured, and with a passkey on a real device.
- [ ] Take a backup and restore it somewhere else.
- [ ] Read [SECURITY_REVIEW.md](SECURITY_REVIEW.md).

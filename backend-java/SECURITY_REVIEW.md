# Security of the Java server

What protects it, what a review found, and what remains yours to do. A review of the code by its author on
30 November 2026. **It was not an independent audit or a penetration test.**

## What protects it

| Concern | Measure | Held by |
|---|---|---|
| Passwords | Argon2id, a few at a time so that a flood cannot exhaust memory | `SignInTest`, `AccountTest` |
| Sessions | `HttpOnly`, `Secure`, `SameSite` cookies; nothing in browser storage; refresh tokens work once, and reuse ends the session | `SignInTest` |
| Guessing | Limits by caller and by account, refused if Redis cannot be asked | `SignInTest`, `AccountTest` |
| Sign-in required | Every address declares its rule; one without answers nobody; open ones are listed one by one | `ContractTest`, `AccessTest` |
| Permissions | Checked by the address and again inside the change; nobody grants or overrules more than they hold | `AdministrationTest`, `TeamTest` |
| Team isolation | Active membership of the team in the address; queries name the team; the database refuses cross-team roles | `TeamTest`, `DatabaseTest` |
| Other sites | `SameSite`, `Origin` and a required header; one exception: an identity provider's post, guarded by state and cookie | `WebTest` |
| Providers | PKCE, state, nonce, issuer and audience checks; no linking by email alone | `SignInTest` |
| Injection | Parameters only; list order and the names in joined queries are fixed in the program | Review |
| Helping the locked out | A permission of its own, rank, proof of who the administrator is, a notice to the owner, and a sign-in cancels a recovery | `AdministrationTest` |
| Viewing as someone | A permission of its own, rank, proof, a reason the person reads; changes and downloads refused; time-limited and checked again at every request; recorded | `SupportTest` |
| Maintenance mode | Refused by the server for every change but signing in and out | `SupportTest` |
| Exported files | Spreadsheet formulas neutralised; exports recorded | `AdministrationTest` |
| Pushed notifications | Encrypted for the one browser; `https` only, no redirects, no private addresses | `WebPushTest` |
| API keys | Kept hashed; only the addresses that say so take one; narrowed at every use to what its maker still holds, in one team; limited by the minute | `IntegrationsModuleTest` |
| Money | Whole numbers of the smallest unit; every change holds the team and the invoice; a request sent again records nothing twice | `BillingModuleTest` |
| Financial records | The database refuses to change an issued invoice or a payment's facts and to remove either, and the running application may not delete them | `BillingModuleTest`, `DatabaseTest` |
| Online payments | The card is typed only on the provider's pages; news is believed only when signed; money is entered once however often it is reported, and what fits no invoice is set aside to be given back; no call to the provider is made inside a change | `BillingPaymentsModuleTest`, `SettingsTest` |
| Plan limits and coupons | Checked inside the change that adds; a coupon's last use goes to one of those asking | `BillingPaymentsModuleTest` |
| Webhooks | `https` and public addresses only, judged again on connecting, no redirects; signed; sent only while whoever set one up may see the event | `IntegrationsModuleTest`, `SettingsTest` |
| Uploads | Pictures are decoded and written anew; size and pixel limits; random names; served only to those who may see them | `ProfileTest`, `PicturesTest` |
| Stored secrets | Tokens and codes hashed; authenticator secrets, waiting messages and browser registrations encrypted; the key can be changed without losing them | `CoreTest` |
| Audit | Every change recorded; the database refuses to alter or remove entries, and the running application lacks the rights to switch that off | `DatabaseTest`, `CommandsTest` |
| Configuration | The server refuses to start in production without https, encrypted mail and real SMS, and never repeats a secret when it says why | `SettingsTest` |
| What leaves for watching | Error reports carry no account or caller and are scrubbed; metrics on a port of their own, and nothing else on it | `ReportTest` |
| Containers | No capabilities (the proxy alone may take low ports), read-only filesystems, no new privileges, no shell in the Java image, database and cache unreachable from outside | `compose.production.yml`, checked by starting it |

## What the review found

| Found | How serious | Now |
|---|---|---|
| Two administrators could each remove the other's access at the same moment, leaving nobody able to manage access: the check did not hold the roles still | Medium | Fixed: changes to who holds access wait for each other |
| A sign-in ended by a change that was then undone stayed refused until it was renewed | Low | Fixed: the mark is undone with the change |
| Printing the settings as a whole would have shown the cache's password. Nothing did | Hardening | Fixed: only the environment and origin are printed |
| The development stack did not allow the CAPTCHA provider's script in the pages' security policy, so a CAPTCHA could not be shown | Not a weakness; broken | Fixed |
| A failure to send an email is logged with the mail server's own words, which can name the recipient | Low (privacy) | Left: it is what an operator needs to find the fault. Treat logs as personal data |

## Dependencies

[java.yml](../.github/workflows/java.yml) searches the libraries named in `pom.xml` for known vulnerabilities with
OSV-Scanner on every push, in a job of its own. **Read that job's result yourself**: it had not run when this was
written, and no search was run on a developer's machine. The screens' libraries are searched in `web.yml`. Keep base
images and libraries current.

## What is left to you

- An independent review or penetration test before relying on it with other people's data.
- Reading the dependency search's results, and updating what it names.
- Real mail, text message, sign-in, CAPTCHA, storage, push and payment services, and a passkey on a real device: all
  are stood in for by tests.
- TLS to the database and cache where they are across a network.
- Alerts: none are shipped for the Java server's metric names.
- Protecting access to the server itself: whoever can run commands on it controls the installation.

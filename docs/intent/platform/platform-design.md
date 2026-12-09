---
parent: high-level-design
prefix: PLAT
---

# Platform

## Context and Design Philosophy

This component is the Spring Boot application's foundation, which every feature component builds
on: how the application is built and started, where its configuration comes from, how it reaches
its database, how the schema is migrated, and how it behaves behind Caddy. It owns no feature of
its own.

Two principles shape it:

- **One way to run, everywhere.** The same jar and the same migrations run in production, in local
  development and in tests. Only the configuration differs, and only through environment variables
  or the developer's `.env` file.
- **Nothing to install but Java.** A developer with Java 21 and this repository can build, test and
  run the app, database included.

## Build

The application is a single Gradle project at the repository root, built with the Gradle wrapper
and the Spring Boot Gradle plugin into exactly one jar file, the executable jar. Java code lives in the `deedleague`
package and its sub-packages.

The jar contains everything production needs and nothing it does not: the embedded PostgreSQL used
for local development and tests is not packaged into it.

## Configuration

Settings come from, highest precedence first:

1. environment variables;
2. a `.env` file in the working directory, when one exists;
3. defaults in the application's own `application.yaml`.

In production the systemd service loads `/etc/deedleague/deedleague.env` as environment variables.
In local development the developer copies
`.env.example` to `.env` and fills it in; Git ignores `.env`. The file uses `NAME=value` lines,
read as Java properties, so values are not quoted. A variable whose value is empty counts as not
set, so the empty lines copied from `.env.example` behave as if absent.

The working directory of the production service is `/` (the systemd unit sets none), which holds no
`.env`.

The test suite never reads a `.env` file, so a developer's local settings cannot leak into tests.

Every environment variable named in the application's packaged configuration is listed in
`.env.example` (see the
[infrastructure design](../infrastructure/infrastructure-design.md#secrets-and-the-environment-file)).
No secret has a default.

## Database

### Connection

When `SPRING_DATASOURCE_URL` is set, the application connects to that database with
`SPRING_DATASOURCE_USERNAME` and `SPRING_DATASOURCE_PASSWORD`. In production these point at the
Lightsail database. If the application is started from the jar without `SPRING_DATASOURCE_URL`, it
fails at start-up with a message naming the missing variable.

### Local development and tests

When the application is run with `./gradlew bootRun` and `SPRING_DATASOURCE_URL` is not set, it
starts an embedded PostgreSQL 18 (the `io.zonky.test` embedded-postgres binaries) and connects to
it. Its data lives in `.data/postgres` at the repository root, which Git ignores, so local data and
sessions survive restarts. Deleting the directory starts afresh.

Development-only code, such as the embedded database and the development sign-in (see the accounts
design), lives in the `dev` source set: `bootRun` adds it to the classpath, and the built jar never
contains it.

The embedded database listens on a free port chosen at start-up, and the application logs its JDBC
URL so a developer can connect with a database tool.

Only one application at a time can use `.data/postgres`. While it does, the application records its
own process ID and start time in `.data/postgres.owner`. A recorded application counts as running
only when a process with that ID and that start time exists, because Windows reuses process IDs. At start-up, PostgreSQL's lock file in `.data/postgres`
decides what happens:

- **No lock file, or a lock file whose process has ended** (a stale lock): the database starts;
  PostgreSQL clears a stale lock itself.
- **The lock names a running PostgreSQL server, and the application recorded in
  `.data/postgres.owner` is still running** (a second `bootRun`): start-up fails with a message
  saying the directory is in use.
- **The lock names a running PostgreSQL server, but the application that started it has ended,
  or none is recorded**: the server is a leftover. On Windows, stopping `bootRun` ends the
  application without its clean-up, so its PostgreSQL keeps running. The new application stops the
  leftover server with PostgreSQL's own `pg_ctl stop` in fast mode (clients disconnected, a clean
  shutdown needing no recovery), then starts the database as usual. If `pg_ctl` cannot be found
  beside the server's executable, or the stop fails, start-up fails with the "in use" message,
  naming the server's process so the developer can end it.

Tests that need a database get their own embedded PostgreSQL 18, created empty for the test run,
with the migrations applied. They never touch `.data/postgres`.

### Migrations

The schema is managed only by Flyway. Migrations are plain SQL files in
`src/main/resources/db/migration`, named `V<number>__<description>.sql`. On start-up the
application applies any pending migrations before it serves a request; if a migration fails, or an
already-applied migration has been edited, the application does not start. An applied migration is
never edited: every change is a new migration.

## Serving behind Caddy

The application trusts `X-Forwarded-Proto`, `X-Forwarded-Host` and `X-Forwarded-For` only from
`127.0.0.1`, where Caddy connects from. Requests therefore see the public scheme, host and client
address, which redirect URIs and secure cookies depend on. The bind address and port are set by the
systemd service (see the infrastructure design); locally the app listens on port 8080.

The JVM's default time zone is UTC, matching the instance, and timestamps are stored as
`timestamptz`.

## Errors and logging

An unexpected error in an `/api` request returns `500` with the body `{"error": "internal_error"}`.
A signed-in request to an `/api` path that matches no endpoint returns `404` with
`{"error": "not_found"}` (requests that are not signed in get `401`; see the
[accounts design](../accounts/accounts-design.md#api)). No stack trace, exception message or SQL
reaches the browser. Feature components define their own
error codes in the same `{"error": "<code>"}` shape.

The application logs to standard output, which systemd's journal collects in production. Logs never
contain secrets, session IDs, CSRF tokens or Facebook tokens.

## Decisions & Alternatives

| Decision | Chosen | Alternatives Considered | Rationale |
|---|---|---|---|
| Local configuration | Spring Boot reads an optional `.env` file as properties | Exporting variables by hand; a third-party dotenv library | Spring Boot can import the file itself with no new dependency, and environment variables still take precedence, so production is unaffected. |
| Embedded PostgreSQL in the jar | Kept out of the production jar | Packaging it and falling back to it when no database is configured | A production instance silently starting an empty local database would look healthy while losing data; failing at start-up is safer, and the jar stays smaller. |
| Local database lifetime | Persistent in `.data/postgres` | A fresh database on every run | Keeps the developer signed in and their test data across restarts; deleting one directory resets it. |
| Leftover local database | Stopped automatically by the next `bootRun` | Failing with a message naming the process for the developer to end | On Windows every stop of `bootRun` leaves the database running, so a leftover is the normal case, not an accident; the owner file still protects a second `bootRun` that is running. |
| Test database | A fresh embedded database per test run | Sharing the local development database | Tests stay independent of whatever the developer has been doing locally, and CI behaves the same. |
| Error responses | `{"error": "<code>"}`, no internal detail | Spring Boot's default error JSON | The default body carries exception details and paths that should not reach browsers, and a single shape is simpler for the web client. |

## Open Questions & Future Decisions

### Deferred

1. **Health check.** Whether the app exposes a health endpoint, and what it checks, is decided with
   the delivery pipeline, which would use it after each deployment.
2. **PostgreSQL major upgrades in local development.** A new embedded PostgreSQL major version
   cannot read `.data/postgres` written by the old one. Until this is automated, the developer
   deletes the directory.

## References

- [Spring Boot: externalized configuration](https://docs.spring.io/spring-boot/reference/features/external-config.html)
- [Spring Boot: running behind a proxy server](https://docs.spring.io/spring-boot/how-to/webserver.html#howto.webserver.use-behind-a-proxy-server)
- [Flyway](https://documentation.red-gate.com/flyway)
- [zonky embedded-postgres](https://github.com/zonkyio/embedded-postgres)

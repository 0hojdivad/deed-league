# Platform — EARS Specs

Design: [platform-design.md](platform-design.md)

"The application" means the DeedLeague Spring Boot application. "A configuration variable" means
an environment variable, or a `NAME=value` line in a `.env` file, that the application reads.

## Build

- [x] **PLAT-BUILD-001**: When `./gradlew build` is run, the build shall produce exactly one jar file: an executable Spring Boot jar containing the application.
- [x] **PLAT-BUILD-002**: The application jar shall contain no embedded PostgreSQL library or PostgreSQL binaries.

## Configuration

- [x] **PLAT-CONF-001**: When a `.env` file exists in the application's working directory, the application shall read each of its `NAME=value` lines as a configuration variable.
- [x] **PLAT-CONF-002**: When a configuration variable is set both as an environment variable and in the `.env` file, the application shall use the environment variable's value.
- [x] **PLAT-CONF-003**: The application shall treat a configuration variable whose value is empty as not set.
- [x] **PLAT-CONF-004**: The application's packaged configuration shall give no default value for any secret: no password, client secret or private key.
- [x] **PLAT-CONF-005**: The repository's `.env.example` shall list every environment variable named in the application's packaged configuration.
- [x] **PLAT-CONF-006**: While the test suite runs, the application shall not read any `.env` file.

## Database connection

- [x] **PLAT-DB-001**: When `SPRING_DATASOURCE_URL` is set, the application shall connect to that database using `SPRING_DATASOURCE_USERNAME` and `SPRING_DATASOURCE_PASSWORD`.
- [x] **PLAT-DB-002**: If the application is started from its jar while `SPRING_DATASOURCE_URL` is not set, then it shall fail at start-up with a message naming `SPRING_DATASOURCE_URL`.

## Local development database

- [x] **PLAT-DB-003**: When the application is run with `./gradlew bootRun` while `SPRING_DATASOURCE_URL` is not set, the application shall start an embedded PostgreSQL 18 database and connect to it.
- [x] **PLAT-DB-004**: The embedded PostgreSQL database started under `./gradlew bootRun` shall keep its data in `.data/postgres` at the repository root, and shall reuse that data on the next run.
- [x] **PLAT-DB-005**: The repository's `.gitignore` shall exclude the `.data/` directory.
- [x] **PLAT-DB-006**: The embedded PostgreSQL database started under `./gradlew bootRun` shall listen on a free TCP port chosen at start-up.
- [x] **PLAT-DB-007**: When the embedded PostgreSQL database started under `./gradlew bootRun` is ready, the application shall log its JDBC URL.
- [x] **PLAT-DB-008**: If, when the application starts under `./gradlew bootRun`, `.data/postgres` is held by a running PostgreSQL server and the application recorded in `.data/postgres.owner` is still running (a process with the recorded ID and start time exists), then the application shall fail at start-up with a message saying that `.data/postgres` is in use.
- [x] **PLAT-DB-011**: While the application started under `./gradlew bootRun` is using `.data/postgres`, it shall record its own process ID and start time in `.data/postgres.owner`.
- [x] **PLAT-DB-012**: When the application starts under `./gradlew bootRun` and `.data/postgres` is held by a running PostgreSQL server whose recorded application (in `.data/postgres.owner`) is no longer running, or for which no application is recorded, the application shall stop that server with `pg_ctl stop` in fast mode and then start the embedded PostgreSQL database.
- [x] **PLAT-DB-013**: When the application starts under `./gradlew bootRun` and `.data/postgres` holds a PostgreSQL lock file whose process is no longer running, the application shall start the embedded PostgreSQL database.
- [x] **PLAT-DB-014**: If the application under `./gradlew bootRun` cannot stop a leftover PostgreSQL server holding `.data/postgres` (`pg_ctl` is not beside the server's executable, or `pg_ctl stop` fails), then the application shall fail at start-up with a message saying that `.data/postgres` is in use and naming the server's process ID.

## Test database

- [x] **PLAT-DB-009**: When the test suite runs tests that use a database, the test suite shall give them an embedded PostgreSQL 18 database created empty for that test run.
- [x] **PLAT-DB-010**: The test suite shall not read or write `.data/postgres`.

## Migrations

- [x] **PLAT-MIG-001**: When the application starts, it shall apply every pending Flyway migration in `src/main/resources/db/migration` before it serves any request.
- [x] **PLAT-MIG-002**: If a Flyway migration fails while the application starts, then the application shall fail at start-up.
- [x] **PLAT-MIG-003**: If an already-applied Flyway migration's file has changed, then the application shall fail at start-up.
- [x] **PLAT-MIG-004**: Every file in `src/main/resources/db/migration` shall be named `V<number>__<description>.sql`.
- [x] **PLAT-MIG-005**: Every timestamp column the migrations create shall have the type `timestamptz`.

## Serving behind Caddy

- [x] **PLAT-WEB-001**: When a request from `127.0.0.1` carries `X-Forwarded-Proto`, `X-Forwarded-Host` or `X-Forwarded-For` headers, the application shall treat their values as the request's scheme, host and client address.
- [x] **PLAT-WEB-002**: When a request from any address other than `127.0.0.1` carries `X-Forwarded-Proto`, `X-Forwarded-Host` or `X-Forwarded-For` headers, the application shall ignore those headers.
- [x] **PLAT-WEB-003**: When the application is run with `./gradlew bootRun`, it shall listen on port 8080.
- [x] **PLAT-WEB-004**: The application shall run with UTC as the JVM's default time zone, whatever the host's time zone.

## Errors and logging

- [x] **PLAT-ERR-001**: If an unexpected error occurs while the application handles a request under `/api`, then the application shall respond with status `500` and the body `{"error": "internal_error"}`.
- [x] **PLAT-ERR-003**: When a signed-in request is made to a path under `/api` that matches no endpoint, the application shall respond with status `404` and the body `{"error": "not_found"}`.
- [x] **PLAT-ERR-002**: The application shall not include a stack trace, exception message or SQL text in any HTTP response body.
- [x] **PLAT-LOG-001**: The application shall write its log output to standard output.
- [x] **PLAT-LOG-002**: The application shall not write secret values, session IDs, CSRF tokens or Facebook tokens to its log output.

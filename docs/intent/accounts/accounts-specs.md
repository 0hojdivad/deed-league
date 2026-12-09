# Accounts and sign-in — EARS Specs

Design: [accounts-design.md](accounts-design.md)

"The application" means the DeedLeague Spring Boot application. "Signed in" means the request
carries the cookie of a DeedLeague session created by a successful Facebook sign-in that has not
ended. "A user record" means a row of the `users` table.

## Facebook sign-in

- [x] **ACCT-SIGNIN-001**: When a browser requests `/oauth2/authorization/facebook`, the application shall redirect it to Facebook's OAuth login dialog, requesting the `public_profile` scope and no other scope.
- [x] **ACCT-SIGNIN-002**: The application shall call Facebook's login dialog, token endpoint and Graph API `/me` endpoint at the Graph API version set in its packaged configuration.
- [x] **ACCT-SIGNIN-003**: When Facebook redirects a browser to `/login/oauth2/code/facebook` with an authorization code, the application shall exchange the code for an access token and read `id`, `name` and `picture` from the Graph API `/me` endpoint.
- [x] **ACCT-SIGNIN-004**: When a Facebook sign-in succeeds, the application shall sign the browser in as the user record for that Facebook ID and redirect it to the return page kept for this sign-in (ACCT-SIGNIN-009), or to `/` when there is none.
- [x] **ACCT-SIGNIN-005**: If a Facebook sign-in is cancelled by the person, or fails at Facebook, at the code exchange or at the `/me` request, then the application shall redirect the browser to the return page kept for this sign-in with `?signin=failed`, or to `/?signin=failed` when there is none, without signing it in.
- [x] **ACCT-SIGNIN-009**: When a browser requests `/oauth2/authorization/facebook?return=<path>`, the application shall keep `<path>` as this sign-in's return page only if it is exactly `/join/` followed by 22 characters from `A`–`Z`, `a`–`z`, `0`–`9`, `-` and `_`, and keep no return page otherwise.
- [x] **ACCT-SIGNIN-006**: The application shall not store a Facebook access token in the database or in a session.
- [x] **ACCT-SIGNIN-007**: When a request for `/oauth2/authorization/facebook` arrives from Caddy (`127.0.0.1`) with `X-Forwarded-Proto: https` and `X-Forwarded-Host: deedleague.com`, the application shall send Facebook the redirect URI `https://deedleague.com/login/oauth2/code/facebook`.
- [x] **ACCT-SIGNIN-008**: If `FACEBOOK_CLIENT_ID` or `FACEBOOK_CLIENT_SECRET` is not set, then the application shall fail at start-up with a message naming each missing variable.
- [x] **ACCT-SIGNIN-009**: If a Facebook sign-in is cancelled or fails, then the application shall leave unchanged any session the browser held before that sign-in began.

## User records

- [x] **ACCT-USER-001**: When a person signs in with a Facebook ID that no user record has, the application shall create a user record holding that Facebook ID, the display name and picture URL from Facebook, and the sign-in time as both `created_at` and `last_signed_in_at`.
- [x] **ACCT-USER-002**: When a person signs in with a Facebook ID that a user record has, the application shall set that record's display name, picture URL and `last_signed_in_at` from the sign-in, and leave its `id` and `created_at` unchanged.
- [x] **ACCT-USER-003**: When two sign-ins with the same Facebook ID, which no user record has, are processed at the same time, the application shall create exactly one user record.
- [x] **ACCT-USER-004**: If Facebook returns no name or a blank name at sign-in, then the application shall set the user record's display name to `Facebook user`.
- [x] **ACCT-USER-005**: If Facebook returns no picture URL at sign-in, then the application shall set the user record's picture URL to null.
- [x] **ACCT-USER-006**: The `users` table shall require a `facebook_id` on every row and allow no two rows the same `facebook_id`.
- [x] **ACCT-USER-007**: The application shall not include any person's Facebook ID in an HTTP response body.

## Sessions

- [x] **ACCT-SESS-001**: The application shall store sessions in PostgreSQL with Spring Session JDBC, in tables created by a Flyway migration.
- [x] **ACCT-SESS-002**: The application shall end a session 30 days after the last request made with it.
- [x] **ACCT-SESS-003**: When the application sets the session cookie for a session that has not ended, the cookie shall be `HttpOnly`, `Secure` and `SameSite=Lax`, with path `/` and a `Max-Age` of 30 days.
- [x] **ACCT-SESS-004**: When a Facebook sign-in succeeds, the application shall give the browser a session ID different from any session ID it held before the sign-in.
- [x] **ACCT-SESS-005**: When the application restarts, every session that had not ended shall remain signed in.
- [x] **ACCT-SESS-006**: If a request's session is signed in as a user record that no longer exists, then the application shall end that session and handle the request as not signed in.
- [x] **ACCT-SESS-007**: The application shall delete ended sessions from the database at least once an hour.
- [x] **ACCT-SESS-008**: When the application responds to a signed-in request under `/api`, it shall re-send the session cookie with a `Max-Age` of 30 days.

## API

- [x] **ACCT-API-001**: When a signed-in request is made to `GET /api/me`, the application shall respond `200` with a JSON object whose only fields are the signed-in user record's `id`, `displayName` and `pictureUrl` (`null` when the record has no picture URL).
- [x] **ACCT-API-002**: When a request that is not signed in, and that passes the CSRF check (ACCT-CSRF-001), is made to any endpoint under `/api` other than `/api/sign-out` and `GET /api/invitations/{token}`, the application shall respond `401` with the body `{"error": "not_signed_in"}` and shall not redirect.
- [x] **ACCT-API-003**: When a signed-in request with a valid CSRF token is made to `POST /api/sign-out`, the application shall end the session, clear the session cookie and respond `204`.
- [x] **ACCT-API-004**: When a request that is not signed in, with a valid CSRF token, is made to `POST /api/sign-out`, the application shall respond `204`.
- [x] **ACCT-API-005**: When the application handles `POST /api/sign-out`, it shall make no request to Facebook.
- [x] **ACCT-API-006**: The application shall not require a signed-in session for any request whose path is outside `/api`.
- [x] **ACCT-API-007**: The application shall not serve Spring Security's generated sign-in page or sign-out page.

## Cross-site request forgery

- [x] **ACCT-CSRF-001**: If a `POST`, `PUT`, `PATCH` or `DELETE` request under `/api` lacks an `X-XSRF-TOKEN` header matching its `XSRF-TOKEN` cookie, then the application shall respond `403`, whether or not the request is signed in.
- [x] **ACCT-CSRF-002**: When the application responds to `GET /api/me`, whether or not the request is signed in, it shall set an `XSRF-TOKEN` cookie that scripts can read.

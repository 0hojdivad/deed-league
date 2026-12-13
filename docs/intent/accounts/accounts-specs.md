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

## Development sign-in

"Development" means the application run with `./gradlew bootRun`, with the `dev` source set on its
classpath. The development sign-in is **offered** when its code is present and this run started the
embedded local database (no database URL was configured). A request is **local** when its address,
as the application sees it after the forwarded headers it trusts, is `127.0.0.1` or `::1`. A
**made-up person** is a user record whose Facebook ID starts with `dev:`; their **name** is their
display name without its ` (test)` ending.

- [x] **ACCT-DEV-001**: The application's built jar shall contain no part of the development sign-in.
- [x] **ACCT-DEV-002**: While the development sign-in is offered, the application shall serve the development sign-in page to local requests at `GET /dev/sign-in`.
- [x] **ACCT-DEV-003**: While running in development with a database URL configured (by `SPRING_DATASOURCE_URL` or any other means), the application shall not offer the development sign-in: `/dev/sign-in` shall answer `404` and the page shall carry no development sign-in tag.
- [x] **ACCT-DEV-004**: If a request for `/dev/sign-in` (or any path under it) is not local, then the application shall respond `404`, including when it carries `X-Forwarded-For: 127.0.0.1` from another address.
- [x] **ACCT-DEV-005**: The development sign-in page shall show a name field with **Sign in**, a button for each made-up person in the database in alphabetical order of name ignoring letter case, each posting that name and never a Facebook ID, and **Remove all test people**, with every name HTML-escaped.
- [x] **ACCT-DEV-006**: When the development sign-in form is posted with a valid CSRF token and a name that, after trimming, removing one trailing `(test)` in any letter case and trimming again, has 1 to 60 characters and no line break or other control character, the application shall create or reuse the made-up person whose Facebook ID is `dev:` followed by that name in lower case (locale-independent), set their display name to that name followed by ` (test)`, their picture to none and their `last_signed_in_at` to now, sign the browser in as them with a new session ID, and redirect to `/`.
- [x] **ACCT-DEV-007**: If the development sign-in form is posted with a name that is not accepted, or without a valid CSRF token, then the application shall sign no one in and show the page again with the message "Please enter a name of 1 to 60 characters." (for a bad name) or respond `403` (for the CSRF token).
- [x] **ACCT-DEV-008**: When the development sign-in page is opened with `?return=<path>` and the person signs in, the application shall redirect to that path if it is an invitation page (exactly `/join/` followed by 22 base64url characters), and to `/` otherwise.
- [x] **ACCT-DEV-009**: When **Remove all test people** is posted with a valid CSRF token, the application shall, in one transaction, delete every made-up person and every deed, friendship, friend request, invitation (and every invitation for a deleted deed), suggestion dismissal, friend removal, Facebook match, group invitation, group removal, dismissed group suggestion, spouse proposal, group membership, achievement and session (by its principal) that involves one; end every spouse group with a made-up person in it; delete every friends group left with only made-up members, with its link; pass a friends group owned by a made-up person to its earliest-joined remaining member who is not made up (the lowest user ID among equals); leave every other user and everything involving only other users unchanged, and show the page again with the message "Removed N test people."
- [x] **ACCT-DEV-010**: While the development sign-in is offered, the application shall add, to local requests only, `<meta name="deedleague-dev-sign-in" content="/dev/sign-in">` to the served page.
- [x] **ACCT-DEV-012**: When the application starts with the development sign-in offered and the local database holds no made-up person, it shall create the sample set (ACCT-DEV-014 to ACCT-DEV-018) in one transaction, so that either all of it or none of it is created, before it starts answering requests.
- [x] **ACCT-DEV-019**: If creating the sample set fails, then the application shall log an error saying that the sample data could not be created, with the cause, and start without it.
- [x] **ACCT-DEV-013**: While the local database holds any made-up person when the application starts, the application shall create no part of the sample set.
- [x] **ACCT-DEV-014**: The sample set shall have five made-up people, Alex, Sam, Jo, Priya and Tom, each exactly as the development sign-in would make them for that name (Facebook ID `dev:` and the name in lower case, display name the name followed by ` (test)`, no picture), so each can be signed in as by name.
- [x] **ACCT-DEV-015**: The sample set shall make exactly these pairs friends: Alex with each of Sam, Jo, Priya and Tom; Sam and Jo; Jo and Priya; Priya and Tom; and a pending friend request from Tom to Sam.
- [x] **ACCT-DEV-016**: The sample set shall have a spouse group of Alex and Sam.
- [x] **ACCT-DEV-017**: The sample set shall have a friends group named "Five-a-side", owned by Alex, with members who joined in the order Alex, Jo, Priya, Tom, and a pending invitation from Alex to Sam; and a friends group named "Book Club", owned by Jo, with members who joined in the order Jo, Sam, Priya; and no group link for either.
- [x] **ACCT-DEV-018**: The sample set shall have the 20 deeds in the accounts design's *Sample data* table, each with that doer, recipient, description, points and state, happening that many days before the server's UTC date when the set is made; recorded by its doer (except Jo's phone charger for Alex, recorded by Alex); a pending deed waiting on its recipient; the removal request asked by Priya; Alex and Sam's four confirmed deeds marked as couple's deeds; and every deed recorded, last changed and (unless pending) answered at noon UTC on the day it happened.
- [x] **ACCT-DEV-011**: While the served page carries the development sign-in tag, the page shall show a **Sign in as a test person** link under **Sign in with Facebook** on the signed-out view and on the invitation page, keeping the invitation page as the `return` path.

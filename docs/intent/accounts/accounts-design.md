---
parent: high-level-design
prefix: ACCT
---

# Accounts and sign-in

## Context and Design Philosophy

This component lets people into DeedLeague and tells the rest of the app who they are. It covers
Facebook Login, the DeedLeague user record, the signed-in session, the "who am I" API and sign-out.
Everything a person does in DeedLeague hangs off the user record defined here.

Three principles shape it:

- **Facebook is the only way in, and only to prove identity.** DeedLeague uses Facebook to learn
  who someone is, then runs its own session. The browser never holds a Facebook token, and the
  server keeps none after sign-in completes.
- **Hold as little personal data as possible.** DeedLeague stores the person's Facebook ID, the
  name and the profile-picture link Facebook shares under `public_profile`, and nothing else from
  Facebook.
- **Stay signed in.** DeedLeague is a phone app people open now and then. A session lasts 30 days
  from last use and survives deploys and restarts.

## Sign-in flow

Sign-in uses Spring Security's OAuth2 client with Facebook as the only registration.

1. The web client sends the browser to `/oauth2/authorization/facebook`, optionally with
   `?return=<path>` naming the page to come back to (see *Returning to an invitation*).
2. The server redirects to Facebook's login dialog, asking for the `public_profile` permission only.
3. Facebook redirects back to `/login/oauth2/code/facebook`. The server exchanges the code for an
   access token and reads `id`, `name` and `picture` from the Graph API `/me` endpoint.
4. The server creates or updates the user record (see below), starts a new session for that user
   and redirects to `/`, or to the return page.
5. If the person cancels, or Facebook or the code exchange fails, the server redirects to
   `/?signin=failed`, or to the return page with `?signin=failed`, and no session is created. A session the browser already had is left exactly
   as it was. The web client shows the message.

The Facebook access token is used only within step 3 and is not stored.

The Graph API version is pinned in the application's configuration rather than taken from Spring
Security's built-in Facebook provider, whose version is long out of date. Upgrading it is a
deliberate change.

### Returning to an invitation

A person who opens a friend's invitation link while signed out signs in from the invitation page
and should land back on it (see the friends design). The only return page allowed is an invitation
page: a path of exactly `/join/` followed by a 22-character base64url token. Any other `return`
value is ignored and the person lands on `/`, so the parameter cannot send anyone to another site.
The server keeps the accepted return path in the session while the person is at Facebook.

### Redirect URIs and the reverse proxy

In production the app sits behind Caddy, which terminates HTTPS. Because the app honours Caddy's
forwarded headers (see the [platform design](../platform/platform-design.md#serving-behind-caddy)),
the redirect URI it sends to Facebook is `https://deedleague.com/login/oauth2/code/facebook`.

The Meta app's valid OAuth redirect URIs are therefore:

- `https://deedleague.com/login/oauth2/code/facebook` (production)
- `http://localhost:8080/login/oauth2/code/facebook` (local development; Facebook allows
  `localhost` while the Meta app is in Development mode)
- `https://deedleague.com/friends/facebook/callback` and
  `http://localhost:8080/friends/facebook/callback`, for connecting Facebook friends (see the friends
  design)

## The user record

The `users` table holds one row per person who has ever signed in:

| Column | Type | Meaning |
|---|---|---|
| `id` | `bigint`, generated | DeedLeague's own user ID. The only user ID the API exposes. |
| `facebook_id` | `text`, unique, not null | The app-scoped user ID Facebook returns. Never sent to the browser. |
| `display_name` | `text`, not null | The `name` Facebook returns. |
| `picture_url` | `text`, nullable | The profile-picture URL Facebook returns, or null when none is given. |
| `created_at` | `timestamptz`, not null | First sign-in. |
| `last_signed_in_at` | `timestamptz`, not null | Most recent sign-in. |

On every sign-in the server looks the person up by `facebook_id`. A new person gets a new row; a
returning person's `display_name`, `picture_url` and `last_signed_in_at` are refreshed from what
Facebook just returned. The insert-or-update is a single statement, so two sign-ins at once for the
same new person cannot create two rows. When Facebook returns no name, or a blank one, the display
name is `Facebook user`.

Facebook's user IDs are scoped to one Meta app: the same person has a different ID under each Meta
app. The production Meta app must therefore never be replaced, or every existing person would
arrive as a stranger with a new account. A separate Meta app for local development is fine,
because local development uses its own database.

When a person removes DeedLeague in their Facebook settings, DeedLeague is not told: their session
carries on until it expires, and their next sign-in asks Facebook for consent again.

Facebook's picture URLs are signed CDN links that expire after some weeks. The stored link is
refreshed at each sign-in. When it fails to load, the web client shows the person's initials.

## Sessions

Sessions are stored in PostgreSQL with Spring Session JDBC. Its tables are created by a Flyway
migration, like every other table, rather than by Spring Session at start-up.

- A session expires 30 days after its last request. Each request extends it.
- The session cookie is `HttpOnly`, `Secure` and `SameSite=Lax`, with path `/` and a `Max-Age` of
  30 days, so it survives the browser being closed. Every signed-in `/api` response re-sends it
  with a fresh 30-day `Max-Age`, so the cookie lasts as long as the session does.
- Signing in always starts a new session ID, so a session ID planted before sign-in is useless.
- Expired sessions are deleted from the database by Spring Session's periodic clean-up, at least
  once an hour.
- A session whose user no longer exists is ended, and the request is treated as not signed in
  (`401` for an API request), never as a server error.

Browsers treat `localhost` as a secure context, so the `Secure` cookie also works in local
development over plain HTTP.

## API

All API endpoints are under `/api` and answer in JSON.

| Endpoint | Method | Signed in | Not signed in |
|---|---|---|---|
| `/api/me` | `GET` | `200` with `{"id": 42, "displayName": "Sam Jones", "pictureUrl": "https://…" }` (`pictureUrl` may be `null`) | `401` |
| `/api/sign-out` | `POST` | `204`; the session is ended and its cookie cleared | `204` (nothing to end) |

Like every state-changing request, `/api/sign-out` needs a valid CSRF token (see below); without
one it gets `403`, signed in or not.

`GET /api/invitations/{token}` (see the friends design) is also answered when not signed in, so an
invitation page can show who sent it. Every other `/api/**` request from someone not signed in gets `401` with the body
`{"error": "not_signed_in"}`, never a redirect, so the web client can decide what to show. Pages and
static files are served to everyone; the web client decides what a signed-out visitor sees.

Signing out ends the DeedLeague session only. It does not sign the person out of Facebook.

Spring Security's generated sign-in and sign-out pages are not served; the web client provides
the only sign-in screen.

### Cross-site request forgery

Every `POST`, `PUT`, `PATCH` and `DELETE` under `/api` must carry a CSRF token. The server sets it in
an `XSRF-TOKEN` cookie that scripts can read, and the web client sends it back in an `X-XSRF-TOKEN`
header (Spring Security's cookie-based CSRF token repository). A state-changing request without a
matching token gets `403`, signed in or not: the CSRF check comes before the sign-in check. Every response to `GET /api/me` sets the `XSRF-TOKEN` cookie, signed in
or not, so the web client holds a token before its first state-changing request.

## Configuration

| Variable | Use |
|---|---|
| `FACEBOOK_CLIENT_ID` | The Meta app's App ID. |
| `FACEBOOK_CLIENT_SECRET` | The Meta app's App Secret. |

Both are listed in `.env.example`. In production they come from the instance's environment file;
in local development, from the developer's `.env` file (see the
[platform design](../platform/platform-design.md)), holding their own development Meta app's
credentials. Without either variable the application cannot sign anyone in, so it fails at
start-up with a message naming the missing variable.

## Decisions & Alternatives

| Decision | Chosen | Alternatives Considered | Rationale |
|---|---|---|---|
| Session storage | Spring Session JDBC in PostgreSQL | In-memory sessions | The app restarts on every deploy, which happens on every push to `main`. In-memory sessions would sign everyone out each time, and an open app would start failing mid-use. |
| Session lifetime | 30 days from last use, persistent cookie | Spring's default 30 minutes idle, cookie ends with the browser | People open a phone app occasionally; signing in on almost every visit would drive them away. The session is guarded by `HttpOnly`, `Secure` and `SameSite=Lax`. |
| Data taken from Facebook | `id`, `name` and `picture` under `public_profile` | Also requesting `email` | No feature needs email. Holding less personal data keeps UK GDPR obligations smaller; email can be requested when a feature needs it. |
| User ID exposed by the API | DeedLeague's own generated `id` | The Facebook app-scoped ID | Keeps Facebook identifiers out of the browser and other users' view, and leaves room for another sign-in method later without changing IDs. |
| Profile pictures | Store Facebook's picture URL, refreshed at each sign-in, initials when it fails | Downloading and storing the image; no pictures | Facebook's URLs expire, but refreshing at sign-in keeps active users' pictures working with no image storage. Storing images would need file storage the stack does not have. |
| Unauthenticated API requests | `401` with a JSON error | Redirect to Facebook | A redirect is meaningless to a `fetch` call; a `401` lets the single-page app show its own sign-in screen. |
| CSRF protection | Spring Security's cookie CSRF token on state-changing `/api` requests | Relying on `SameSite=Lax` alone | `SameSite=Lax` blocks most cross-site posts, but not those from same-site subdomains or older browsers; the token closes the gap at little cost. |
| Page after sign-in | `/`, or the invitation page sign-in started from | Always `/`; returning to any page the person started from | Someone opening an invitation must land back on it to accept it. Allowing only invitation paths keeps the return from becoming an open redirect; other pages have no need yet. |
| Removing DeedLeague in Facebook | Not handled; the session runs until it expires | Handling Facebook's deauthorize callback to end sessions | The callback needs a signed-request endpoint, and the person has already chosen to leave; their DeedLeague data is not shared further by an open session. |
| Graph API version | Pinned in configuration | Spring Security's built-in Facebook provider settings | The built-in settings point at a long-retired Graph API version, which Facebook silently upgrades; pinning makes the version visible and its upgrades deliberate. |

## Open Questions & Future Decisions

### Deferred

1. **Account deletion and Meta's data-deletion requirement.** Meta requires a data-deletion URL or
   instructions before the app can go Live. How a person deletes their DeedLeague account, and what
   happens to their deeds and friendships, depends on the social features' design.
2. **Pictures of inactive people.** A person who has not signed in for weeks keeps an expired
   picture link, so friends see their initials. Revisit if this is common once friends exist.

## References

- [Spring Security OAuth2 Login](https://docs.spring.io/spring-security/reference/servlet/oauth2/login/index.html)
- [Spring Session JDBC](https://docs.spring.io/spring-session/reference/configuration/jdbc.html)
- [Facebook Login for the Web: manual flow](https://developers.facebook.com/docs/facebook-login/guides/advanced/manual-flow)
- [Graph API: User](https://developers.facebook.com/docs/graph-api/reference/user/)

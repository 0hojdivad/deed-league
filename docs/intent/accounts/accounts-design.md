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

### Development sign-in

Trying anything between two people (friends, invitations, deeds) needs several DeedLeague users, and
each would otherwise need its own Facebook account with a role on the Meta app. Under
`./gradlew bootRun` only, a **development sign-in** lets the developer sign in as made-up people
instead.

- **Only in development, only with the local database.** Its code lives in the `dev` source set,
  which `bootRun` adds to the classpath and the jar never contains, so the deployed application cannot
  offer it. It is also switched on only when this run actually started the embedded local
  database: with a database URL configured by any means (`SPRING_DATASOURCE_URL`, `.env` or a
  property, pointing at any other database, production included), it does not exist, so made-up
  people can only ever be created in the local database. As a further guard, it answers only
  requests from the machine itself (`127.0.0.1` or `::1`, as the application sees the address after
  the forwarded headers it trusts); anything else gets `404`. `bootRun` listens on every network
  interface, so a phone on the same network can open the app, but it is never offered the
  development sign-in.
- **The page.** `/dev/sign-in` is a small server-rendered page, in the app's style, with a name field
  and **Sign in**, and a button for each made-up person signed in before, in alphabetical order (ignoring
  letter case), to switch quickly. Each button posts the person's name, never their `dev:` ID, since no response ever
  carries a Facebook ID. Every name on the page is HTML-escaped.
- **The person.** Signing in as a name creates or reuses a user record whose Facebook ID is `dev:`
  followed by the name in lower case (locale-independent, so one name never becomes two people),
  with no picture. Real Facebook IDs are digits only, so these can never clash with a real person.
  "Sam" and "sam" are therefore the same person; as with Facebook sign-in, the display name is set
  on every sign-in, so the latest spelling shows. The display name is the name followed by
  ` (test)`, such as "Sam (test)", so a made-up person, and every friendship and deed with them, is
  easy to tell apart wherever their name appears. A typed name that already ends in "(test)" has
  that ending removed first, so it is never doubled, and "(test)" alone is not a name. The name follows the rules for names: 1 to 60
  characters on one line, trimmed.
- **Clearing them.** Made-up people are kept in the local database across restarts, with everything
  they did. **Remove all test people** on the page deletes every made-up person and everything that
  involves them: deeds (including deeds between them and real people), friendships, friend requests,
  invitations they made or used, suggestions, dismissals, removals, Facebook matches, their sessions,
  and their part in groups. A spouse group with a made-up person in it ends; a friends group left with
  only made-up people is deleted, with its link; one that keeps a real member loses the made-up ones,
  and if a made-up person owned it, it passes to the earliest-joined remaining real member, as when
  an owner leaves. Their group invitations, removals, dismissed group suggestions, spouse proposals
  and achievements go too. A real person's deed invitation that a made-up person accepted goes with its deed; a
  real person's personal link stays, since accepting one is not recorded on the link. The deletion
  runs in one transaction, so it removes everything or nothing. Real people and everything only
  between real people are left as they were. The page
  then says "Removed N test people."; a name it cannot accept gets "Please enter a name of 1 to 60
  characters."
- **The session.** Sign-in works as after a Facebook sign-in: a new session ID, the same 30-day
  session and cookie, and a CSRF token required on the form. It accepts the same `return` page as
  Facebook sign-in (an invitation page), so invitation links can be tried too.
- **Finding it.** While the development sign-in exists, the web client shows a **Sign in as a test
  person** link under **Sign in with Facebook**, on the signed-out view and the invitation page.
  The server tells the page by adding a `<meta name="deedleague-dev-sign-in">` tag, only to requests
  from the machine itself; without it (in the jar, or from another device), the link never appears.

Made-up people are otherwise ordinary users in the local database: they can be friends, record
deeds, accept invitations and join groups. Facebook friends cannot be connected for them, since they
have no Facebook account.

#### Sample data

So there is something to look at straight away, the development sign-in starts with a **sample
set** of made-up people, friendships, groups and deeds. Whenever the application starts with the
development sign-in offered and the local database holds no made-up people, it creates the set, in
one transaction, before it starts answering requests. If creating it fails, the application logs an
error saying so and starts anyway, without the set: a broken sample must never stop development. So the first run has it, and **Remove all test people** followed by a restart brings
a fresh copy; while any made-up person exists, including one the developer made, nothing is added.

The set is made directly in the database, as the people would have left it, and uses the same
records as the app (no separate kind of data):

- **People:** Alex, Sam, Jo, Priya and Tom, each a made-up person as if signed in by that name
  ("Alex (test)" and so on).
- **Friendships:** Alex with each of the others, Sam–Jo, Jo–Priya and Priya–Tom. Sam and Priya are
  not friends but share Alex and Jo, so each is suggested to the other.
- **Spouse group:** Alex and Sam.
- **Friends groups:** *Five-a-side*, owned by Alex, with Jo, Priya and Tom; and *Book Club*, owned by
  Jo, with Sam and Priya; members joined in the order listed. Alex has invited Sam to *Five-a-side*,
  still pending. Neither group has a link until its owner asks for one.
- **Friend request:** Tom has asked Sam to be friends, still pending, so Sam sees an incoming
  request.
- **Deeds,** each dated a number of days before the day the set is made, so every date range on the
  dashboard and leaderboards shows something different:

| Doer → recipient | What | Points | Days ago | State |
|---|---|---|---|---|
| Alex → Sam | Breakfast in bed | 30 | 2 | confirmed, a couple's deed |
| Sam → Alex | Took the bins out without being asked | 5 | 1 | confirmed, a couple's deed |
| Sam → Alex | Planned a surprise date night | 75 | 20 | confirmed, a couple's deed |
| Alex → Sam | Assembled the flat-pack wardrobe | 50 | 60 | confirmed, a couple's deed |
| Alex → Jo | A lift to the airport | 30 | 4 | confirmed |
| Jo → Alex | Lent a phone charger for the day | 5 | 10 | confirmed |
| Priya → Alex | Picked up shopping | 10 | 3 | confirmed |
| Tom → Alex | Helped move house | 50 | 150 | confirmed |
| Alex → Tom | Cooked dinner | 20 | 40 | confirmed |
| Alex → Priya | Helped with a CV | 30 | 70 | confirmed |
| Jo → Priya | Bought a coffee | 1 | 0 | confirmed |
| Priya → Jo | Watered the plants for a week | 20 | 25 | confirmed |
| Priya → Tom | Looked after the pets for a week | 75 | 90 | confirmed |
| Tom → Priya | Fixed a flat tyre | 20 | 6 | confirmed |
| Sam → Jo | Lent a ladder | 5 | 12 | confirmed |
| Jo → Sam | Cooked dinner | 20 | 200 | confirmed |
| Tom → Priya | Washed the car | 10 | 15 | confirmed, Priya has asked to remove it |
| Tom → Alex | Remembered a birthday | 100 | 8 | declined by Alex |
| Jo → Alex | Fed the cat at the weekend | 10 | 1 | pending, recorded by Jo, waiting on Alex |
| Alex → Sam | Did the washing-up when it was their turn | 10 | 0 | pending, recorded by Alex, waiting on Sam |

Each deed is recorded by its doer and answered by its recipient, except Jo lending Alex a phone
charger, which Alex recorded as thanks and Jo confirmed, so both ways of recording appear. The
couple's deeds are marked as couple's deeds, as if confirmed while Alex and Sam were a couple. Every
deed was recorded, last changed and answered at noon UTC on the day it happened, so the deeds history
lists them by day.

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
| Marking made-up people | " (test)" added to their display name | A new field in every user object the API returns | Marks them everywhere their name appears, without changing the API or the web client. |
| Trying features with several people locally | A development-only sign-in as made-up people | A Facebook test or tester account per person; a fake Facebook in development | Each extra Facebook account needs Meta app roles and accepting invitations; a fake Facebook would mean pointing development at different Facebook URLs. Keeping it in the `dev` source set, and loopback-only, means it cannot reach production. |
| Development sample data | Made at start-up whenever the local database has no made-up people, dated relative to that day | Made once, with a brand-new local database; a button on the development sign-in page; fixed dates | Something to look at from the first run, and a fresh copy after removing test people and restarting, while never adding to people the developer made. Relative dates keep every date range showing something; fixed dates would drift out of the recent ranges. |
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

---
parent: high-level-design
prefix: WEB
---

# Web client

## Context and Design Philosophy

This component is what a person sees in their browser. In this version it is a single, unstyled
page at `/` whose job is to prove Facebook sign-in end to end on the deployed app: it lets a person
sign in, shows who they are signed in as, or that sign-in did not complete, and lets them sign out.
The visual style, branding, navigation and the social-feature pages are designed later (see
*Open Questions & Future Decisions*), on top of this page.

Two principles shape it:

- **The server is the only source of truth about sign-in.** The page never guesses: it asks
  `GET /api/me` and shows what the answer means.
- **Plain web platform, no build step.** One HTML file and one JavaScript module, served as static
  files by Spring Boot, using only what current mobile browsers provide.

## The page

`/` serves `index.html` and its script `app.js`, both static files of the application. `/`,
`/index.html` and `/app.js` are served with `Cache-Control: no-cache`, so after a deploy browsers check for the new version instead of running a
cached old one. The page has a viewport set for phones and readable default text without any
stylesheet. It fetches nothing (scripts, styles, fonts, images, API calls) from other sites except
the profile picture; the sign-in link navigates to Facebook, which is not a fetch. A message saying the app
needs JavaScript is part of the page and is removed by the script as soon as it runs, so it stays
visible when JavaScript is off.

When the page loads it requests `GET /api/me` and shows exactly one of four states. Until the answer
arrives it shows **Checking**: "Checking sign-in…". Then:

| `/api/me` answers | The page shows |
|---|---|
| `200` | **Signed in**: "Signed in as" followed by the display name, the profile picture, and a **Sign out** button. |
| `401` | **Signed out**: a **Sign in with Facebook** link to `/oauth2/authorization/facebook`. |
| anything else; no answer within 10 seconds; or a `200` whose body is not a JSON object with a `displayName` | **Unavailable**: a message that the app could not be reached, and a **Try again** button that repeats the request. |

**Try again** is disabled while its request is in flight, so a double tap sends one request. When
the browser shows the page from its back/forward cache (for example, pressing Back after signing
out), the page asks `GET /api/me` again rather than showing what it showed before.

The display name is inserted as text, never as HTML, so a name containing markup is shown
literally. When the person has no picture URL, or the picture fails to load, the page shows their
initials instead: the first whole character of each of the first two words of the display name,
uppercased, where words are separated by any run of whitespace. A whole character is what a reader sees as one character, so an accented letter or an
emoji is never split ("sam jones" gives "SJ", "Émile" gives "É").

### Sign-in outcome

Accounts redirects the browser to `/` after a successful sign-in and to `/?signin=failed` after a
cancelled or failed one. When the page is opened with `signin=failed` in its query string, it shows
the message "Sign-in with Facebook didn't complete. Please try again." together with whichever state
`/api/me` gives (normally signed out). It then removes the query string from the address bar, so
reloading the page does not show the message again.

### Signing out

**Sign out** sends `POST /api/sign-out` with the `X-XSRF-TOKEN` header set to the value of the
`XSRF-TOKEN` cookie, which the earlier `GET /api/me` set. **Sign out** is disabled while this is in
flight. On `204` the page shows the signed-out state; the `204` already says the session has ended,
so it does not ask `/api/me` again. On `403`, the token was stale: the page requests `GET /api/me`,
which sets a fresh token, and sends the sign-out once more. If that `/api/me` answers `401`, the
session has already ended, so the page shows the signed-out state without retrying. If sign-out still
does not answer `204`, the page shows the message "Sign-out didn't work. Please try again." and stays
in the signed-in state.

### Accessibility

The sign-in link and the buttons are real `<a>` and `<button>` elements, the picture has the
display name as its alternative text, and the outcome and error messages are in a polite live
region so screen readers announce them.

## Testing

The page is tested with Playwright for Java, driving the Chrome installed on the machine (and on
CI) against the application started on a random port with the fake Facebook from the accounts
tests. No browser is downloaded by the build.

## Decisions & Alternatives

| Decision | Chosen | Alternatives Considered | Rationale |
|---|---|---|---|
| Scope of this version | One unstyled page: sign in, the outcome, sign out | The full styled shell with branding and navigation | Proving Facebook sign-in on the deployed app comes first; styling and pages build on a working sign-in. |
| Where sign-in state comes from | `GET /api/me` on every load | Remembering the state in browser storage | The session can end on the server (expiry, sign-out elsewhere, a deleted user); asking each time is always right. |
| Inserting the display name | As text (`textContent`) | Building HTML strings | Facebook names are user-controlled; inserting them as HTML would allow script injection. |
| Missing or broken picture | The person's initials | A generic silhouette; nothing | Facebook's picture links expire; initials still tell people apart without an image file. |
| A stale CSRF token at sign-out | Fetch a fresh token through `/api/me` and retry once | Showing the error straight away | The token cookie can be replaced in another tab; one retry hides that from the person without looping. |
| Caching of the page and script | `Cache-Control: no-cache` | Default browser caching; versioned file names | A cached old script after a deploy could call APIs that have changed. Revalidating two small files costs little; versioned names need a build step this version does not have. |
| Message when JavaScript is off | A paragraph in the page that the script removes | A `<noscript>` element | Browser automation that turns scripts off still parses `<noscript>` as if they were on, so its message could not be tested; a removed paragraph behaves the same for people. |
| `signin=failed` after showing it | Removed from the address bar | Left in place | A reload, or a bookmark of the page, would otherwise show a stale failure. |
| Browser tests | Playwright for Java with the installed Chrome | Node's test runner with jsdom; HtmlUnit | Tests what people actually see in a real browser while keeping the build Java-only; HtmlUnit's JavaScript engine lags real browsers, and Node would add a second toolchain. |
| App name on the page | Not shown | Hard-coding "DeedLeague" | Branding comes from environment variables and is designed with the visual style; the page's text works without a name until then. |

## Open Questions & Future Decisions

### Deferred

1. **Visual style.** Mauve, orange and blue gradients, dark frosted-glass cards, and a bold display
   font. Anton (SIL Open Font License) can be self-hosted freely; Pricedown needs a paid MyFonts
   webfont licence before it can be used on the website, so the display font is to be chosen with
   the style.
2. **Branding.** Decided: the server fills the app name and colours from environment variables
   (with defaults) into `index.html`, so they show before any script runs.
3. **Fonts.** Decided: font files are self-hosted, so no third party sees visitors' addresses.
4. **Routing.** Decided: the History API, with clean paths such as `/friends`. When a second page
   exists, every page path outside `/api` serves `index.html`, which changes the platform's handling
   of unknown pages.
5. **Security headers.** A Content-Security-Policy and related headers, to be set with the styled
   shell once its resources (fonts, picture hosts) are known.

## References

- [Playwright for Java](https://playwright.dev/java/)
- [Accounts design](../accounts/accounts-design.md): the sign-in flow, `/api/me`, `/api/sign-out` and CSRF.

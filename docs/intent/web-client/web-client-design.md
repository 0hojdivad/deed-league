---
parent: high-level-design
prefix: WEB
---

# Web client

## Context and Design Philosophy

This component is what a person sees in their browser. In this version it is a single page at `/`,
branded and styled, whose job is to prove Facebook sign-in end to end on the deployed app: it lets
a person sign in, shows who they are signed in as, or that sign-in did not complete, and lets them
sign out. Navigation and the social-feature pages are designed later (see *Open Questions & Future
Decisions*), on top of this page and its style.

Three principles shape it:

- **The server is the only source of truth about sign-in.** The page never guesses: it asks
  `GET /api/me` and shows what the answer means.
- **Plain web platform, no build step.** One HTML file, one JavaScript module and plain CSS, served
  by Spring Boot, using only what current mobile browsers provide.
- **One build, many brands.** The app's name, tagline, colours and logo come from environment
  variables, so the same jar can run under another brand without a rebuild.

## The page

`/` serves `index.html` and its script `app.js`. `/`, `/index.html`, `/app.js`, `/styles.css` and
`/brand.css` are served with `Cache-Control: no-cache`, so after a deploy or a branding change
browsers check for the new version instead of using a cached old one. The page has a viewport set
for phones. It fetches nothing (scripts, styles, fonts, images, API calls) from other sites except
the profile pictures of the people it shows and a logo configured as an `https` address (see
*Branding*); the sign-in link
navigates to Facebook, which is not a fetch. A message saying the app needs JavaScript is part of
the page and is removed by the script as soon as it runs, so it stays visible when JavaScript is
off.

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

## Views and routing

The page shows one **view** at a time, chosen by its path: **home** at `/` (the sign-in states
above), and the views other components own: **friends** at `/friends` and **invitation** at
`/join/<token>` (see the friends design), **deeds** at `/deeds` (see the deeds design), and
**groups** at `/groups` and **group** at `/groups/<id>` (see the groups design). The server answers each view's path with the same page;
other paths outside `/api` are not pages and get the platform's not-found answer.

Moving between views uses the History API: following a link inside the app changes the view and the
address without reloading the page, and the browser's Back and Forward buttons move between views.
The app name in the header links home. While signed in, the home view has **Deeds**, **Friends**
and **Groups** links, and below them the person's **dashboard** (see the dashboard design).

### When a view's request fails

The friends, deeds, groups and group views each fill themselves from the API, when opened and again
after the person acts on them. If any of a filling's requests fails, the page asks `GET /api/me` once
for that filling to find out why:

- **Signed out** (the session has ended): it shows the signed-out state, as on loading the page.
- **Unavailable**: it shows the unavailable state, with **Try again**.
- **Still signed in**: the problem is that one request, so the view stays as it is (whatever it
  already showed, or empty on its first filling) and the message area says "That didn't work.
  Please try again." It does not fill itself again by itself; acting on it, moving to the view
  again, or reloading does.

A failure that arrives after the person has moved to another view is ignored, so it never disturbs
the view now shown.

So a request that keeps failing costs one extra `GET /api/me`, never a loop. The dashboard and its
achievements section say so in the same way (see their designs). A group's view whose group is not
found is not a failure: it says the group could not be found (see the groups design).

## Branding

Six settings, each an environment variable with a default. As everywhere in the app, an empty
value counts as unset, so the default applies.

| Setting | Variable | Default |
|---|---|---|
| App name | `BRAND_NAME` | `DeedLeague` |
| Tagline | `BRAND_TAGLINE` | `Track your good deeds and see who is the best` |
| Primary colour | `BRAND_COLOUR_PRIMARY` | mauve, `#9B5DE5` |
| Secondary colour | `BRAND_COLOUR_SECONDARY` | orange, `#FF8C42` |
| Accent colour | `BRAND_COLOUR_ACCENT` | blue, `#3A86FF` |
| Logo | `BRAND_LOGO_URL` | `/brand/logo.svg`, a simple mark shipped with the app |

Every value is trimmed of leading and trailing whitespace, and a value that is only whitespace
counts as unset. The name and tagline are any text. A colour is six-digit hex, `#RRGGBB` (either case). The logo is a
path on this site starting with `/`, or an `https://` address with a host; a value starting with `//` or `/\`
is not a path on this site, since browsers read it as an address on another site. A colour or logo value of any other
form stops the application at start-up with a message naming the variable, as a missing required
setting does, so a typo is found at deploy rather than as a broken page. Three-digit colours such as `#F80` are
not accepted. The settings are read at start-up, so a change takes effect when the application
restarts (`infra/write-env.sh` restarts it after writing the environment file).

### Filling the page

The server fills the name, tagline, logo and primary colour into `index.html` when serving it, so
they show before any script runs. `index.html` holds placeholders, which the server replaces once at
start-up with the HTML-escaped values; a name or tagline containing markup is shown literally. Each
placeholder is replaced once, and an inserted value is never searched for further placeholders.
`/` and `/index.html` both serve the filled page; the unfilled file is never served. The name is the
page title and the main heading, the tagline sits under it, and the logo is shown beside the name
(with empty alternative text, since the name is next to it) and is the page's icon. The logo is
shown in a box 48px tall and no wider than the column, scaled to fit inside it without distortion. If it fails to load, the
page hides it, leaving the name and tagline.

The colours are served as a small stylesheet, `/brand.css`, generated at start-up, which sets them
as CSS custom properties: `--brand-primary`, `--brand-secondary` and `--brand-accent`. For each
colour it also sets an *ink* colour (`--brand-primary-ink` and so on): black or white, whichever has
the higher contrast against that colour, for text drawn on it. The page's `theme-color` (the
browser bar colour on phones) is the primary colour.

## Visual style

The page is designed for phone widths (about 375px) first; on wider screens the content keeps a
phone-sized column, at most 480px wide, centred.

- **Background:** a gradient across the whole viewport from the primary colour through the accent
  colour to the secondary colour, darkened so white text and the cards stand out. The page is always
  this dark style; there is no light theme.
- **Cards:** each state is shown on a dark, translucent, frosted-glass card (a blurred backdrop,
  rounded corners, a faint light border). Where the browser cannot blur the backdrop, the card is
  more opaque instead, so its text stays readable.
- **Type:** the app name and headings use **Anton**, self-hosted, in capitals; body text uses the
  system font. If Anton cannot load, headings fall back to Impact, then Arial Narrow Bold, then any
  sans-serif font. Text on the cards is white or near-white. Long words wrap rather than making the
  page scroll sideways.
- **Header:** the logo, the app name and the tagline sit above the card in every state, and with
  JavaScript off, when the card holds the message that the app needs JavaScript. Everywhere but the
  landing view, the header is compact: a 48px logo beside the app name, and the tagline below.
- **Landing view:** someone signed out at `/` sees a full-screen **hero** that fills the first screen
  of the phone. The logo, at 96px, sits centred above the app name, which is set very large in Anton
  (as large as the column allows, wrapping long names rather than scrolling sideways); the tagline
  follows, centred. The sign-in card sits at the bottom of the screen, within thumb reach, with
  **Sign in with Facebook** (and, in development, **Sign in as a test person**); "the screen" is the
  height left visible while a phone browser shows its toolbars, so the button is never behind them.
  On a screen too short for all of it, such as a phone on its side, the card follows the tagline and
  the page scrolls. Messages, such as a failed sign-in, appear just above the card, where they are
  seen. While the page is still checking whether someone is signed in, it shows the compact header:
  most people opening the app are still signed in, and go straight to their dashboard. The hero keeps the
  gradient background, and on a wider screen stays in the 480px column. Signing in, or opening any
  other view, returns to the compact header.
- **Controls:** **Sign in with Facebook**, **Sign out** and **Try again** are large, full-width
  buttons at least 44px tall, in the secondary colour with its ink colour for text. The sign-in
  control stays a link that looks like a button.
- **Signed in:** the profile picture (or the initials, on an accent-colour disc) is a circle, above
  the display name.
- **Focus:** every control has a clearly visible focus outline.

Anton's `.woff2` file and its licence (SIL Open Font License) are part of the application, served
from `/fonts/`. The font is used with `font-display: swap`, so text shows in a fallback font rather
than staying invisible while it loads. The font file never changes under the same name, so it is
served with a cache lifetime of one year.

## Testing

The page is tested with Playwright for Java, driving the Chrome installed on the machine (and on
CI) against the application started on a random port with the fake Facebook from the accounts
tests. No browser is downloaded by the build.

## Decisions & Alternatives

| Decision | Chosen | Alternatives Considered | Rationale |
|---|---|---|---|
| Landing view | A full-screen hero: large logo and name, tagline, sign-in card at the bottom | The compact header above the sign-in card, as on every other view; a hero with feature cards | First impressions are of the brand, and the one thing to do, signing in, is where a thumb reaches. Explaining features is left to the app itself. |
| A view's request failing while signed in | Keep the view, say it didn't work, and wait for the person | Asking who is signed in and drawing the view again; retrying after a delay | Drawing again repeats for as long as the request fails, sending requests without end; an automatic retry hides the failure and adds load. One check of `GET /api/me` still catches an ended session. |
| Scope of this version | One branded, styled page: sign in, the outcome, sign out | Adding navigation and pages now | Proving Facebook sign-in on the deployed app comes first; navigation and pages build on a working sign-in and an established style. |
| Where sign-in state comes from | `GET /api/me` on every load | Remembering the state in browser storage | The session can end on the server (expiry, sign-out elsewhere, a deleted user); asking each time is always right. |
| Inserting the display name | As text (`textContent`) | Building HTML strings | Facebook names are user-controlled; inserting them as HTML would allow script injection. |
| Missing or broken picture | The person's initials | A generic silhouette; nothing | Facebook's picture links expire; initials still tell people apart without an image file. |
| A stale CSRF token at sign-out | Fetch a fresh token through `/api/me` and retry once | Showing the error straight away | The token cookie can be replaced in another tab; one retry hides that from the person without looping. |
| Caching of the page and script | `Cache-Control: no-cache` | Default browser caching; versioned file names | A cached old script after a deploy could call APIs that have changed. Revalidating two small files costs little; versioned names need a build step this version does not have. |
| Message when JavaScript is off | A paragraph in the page that the script removes | A `<noscript>` element | Browser automation that turns scripts off still parses `<noscript>` as if they were on, so its message could not be tested; a removed paragraph behaves the same for people. |
| `signin=failed` after showing it | Removed from the address bar | Left in place | A reload, or a bookmark of the page, would otherwise show a stale failure. |
| Browser tests | Playwright for Java with the installed Chrome | Node's test runner with jsdom; HtmlUnit | Tests what people actually see in a real browser while keeping the build Java-only; HtmlUnit's JavaScript engine lags real browsers, and Node would add a second toolchain. |
| Where branding comes from | Environment variables with defaults | Hard-coding the brand in the files | The same jar can run under another brand; the defaults mean a deployment needs no branding settings. |
| How branding reaches the page | Name, tagline and logo filled into `index.html` at start-up; colours in a generated `/brand.css` | A template engine; the script fetching the brand and filling it in | Filled-in HTML shows the brand before any script runs; a few placeholders do not justify a template engine. Colours in a stylesheet rather than an inline `<style>` keep a future Content-Security-Policy free of inline styles. |
| Invalid colour or logo setting | Start-up fails, naming the variable | Falling back to the default | A typo in a deployment setting should be noticed at deploy, not hidden behind a page that looks different from what was configured. |
| Text on brand colours | Black or white, picked for contrast at start-up | Always white; a configured ink colour per brand colour | Any configured colour stays readable, without more settings. |
| Logo source | A path on this site or an `https` address | Site paths only | An operator can use their own logo without rebuilding the jar; a site path keeps the "nothing from other sites" property when that matters. |
| Display font | Anton, self-hosted | Pricedown | Anton is free under the SIL Open Font License; Pricedown needs a paid webfont licence. Self-hosting means no third party sees visitors' addresses. |
| Which paths serve the page | Each view's own paths | Every path outside `/api` | Unknown paths keep a real not-found answer instead of a blank view, and each view states its paths. |
| Colour scheme | Always dark | A light theme following the system setting | The frosted-glass style is designed dark; one scheme is one thing to keep readable. |
| Frosted glass where unsupported | A more opaque card | No fallback | Without the blur, a translucent card over a bright gradient can make text hard to read. |

## Open Questions & Future Decisions

### Deferred

1. **Navigation for more views.** A tab bar or menu, when there are more views than home and friends.
2. **Security headers.** A Content-Security-Policy and related headers. The page's resources are now
   known (its own files, Facebook's picture host, and a configured `https` logo host); the policy is
   to be set as its own change.
3. **Touch icon.** iOS uses a PNG `apple-touch-icon` for home-screen icons rather than the SVG
   icon; a PNG would need generating from the configured logo.

## References

- [Playwright for Java](https://playwright.dev/java/)
- [Accounts design](../accounts/accounts-design.md): the sign-in flow, `/api/me`, `/api/sign-out` and CSRF.

# Web client — EARS Specs

Design: [web-client-design.md](web-client-design.md)

"The page" means the web client's page served at `/` (`index.html` with its script `app.js`), as
the browser shows it. "The application" means the DeedLeague Spring Boot application. The page's
four states are **checking**, **signed in**, **signed out** and **unavailable**, as the design
describes them. "The brand colours" are the primary, secondary and accent colours set by
`BRAND_COLOUR_PRIMARY`, `BRAND_COLOUR_SECONDARY` and `BRAND_COLOUR_ACCENT` (or their defaults); a
colour's "ink" is the text colour `/brand.css` gives for it. "The card" is the element showing the
current state. "Controls" are **Sign in with Facebook**, **Sign out** and **Try again**.

## Serving the page

- [x] **WEB-PAGE-001**: When a browser requests `/`, the application shall respond `200` with the web client's `index.html`.
- [x] **WEB-PAGE-002**: The application shall serve `/`, `/index.html`, `/app.js`, `/styles.css` and `/brand.css` with the header `Cache-Control: no-cache`.
- [x] **WEB-PAGE-003**: The page shall set its viewport to the device width with an initial scale of 1.
- [x] **WEB-PAGE-004**: The page shall fetch no resource (script, stylesheet, font, image or API request) from any origin other than its own, apart from the profile pictures of the people it shows (the signed-in person, and others such as group members) and a logo configured as an `https://` address; following the **Sign in with Facebook** link is navigation, not a fetched resource.
- [x] **WEB-PAGE-005**: While JavaScript is turned off in the browser, the page shall show a message saying that the app needs JavaScript.
- [x] **WEB-PAGE-006**: The application shall serve the Anton font file under `/fonts/` with a `Cache-Control` header whose `max-age` is `31536000`.
- [x] **WEB-PAGE-007**: The application shall serve the text of Anton's SIL Open Font License at `/fonts/OFL.txt`.

## Views and routing

- [x] **WEB-ROUTE-001**: When a browser requests `/friends`, `/deeds`, `/groups`, `/groups/<anything>` or `/join/<anything>`, the application shall respond `200` with the filled page and `Cache-Control: no-cache`.
- [x] **WEB-ROUTE-002**: The page shall show the home view at `/`, the friends view at `/friends`, the deeds view at `/deeds`, the groups view at `/groups`, a group's view at `/groups/<id>`, and the invitation view at `/join/<token>`.
- [x] **WEB-ROUTE-003**: When a link to another view inside the app is followed, the page shall show that view and change the address without reloading the page.
- [x] **WEB-ROUTE-004**: When the browser's Back or Forward button moves to another address of the app, the page shall show that address's view.
- [x] **WEB-NAV-001**: The page shall make the app name in the header a link to `/`.
- [x] **WEB-NAV-002**: While the person is signed in, the home view shall show a **Deeds** link to `/deeds`, a **Friends** link to `/friends` and a **Groups** link to `/groups`.

## When a view's request fails

- [x] **WEB-FAIL-001**: If any request that the friends, deeds, groups or group view makes to fill itself (when opened, or again after the person acts on it) fails or answers other than `200` (apart from a group view's `404`, which says the group could not be found), then the page shall request `GET /api/me` once for that filling, however many of its requests failed.
- [x] **WEB-FAIL-004**: If a request fails after the person has moved to another view, then the page shall neither request `GET /api/me` for it nor show a message, leaving the view now shown as it is.
- [x] **WEB-FAIL-002**: When that `GET /api/me` answers `401`, the page shall show the signed-out state; when it answers anything else but a signed-in person (as in WEB-STATE-005, WEB-STATE-010 and WEB-STATE-011), the unavailable state.
- [x] **WEB-FAIL-003**: When that `GET /api/me` answers with the signed-in person, the page shall keep the view as it was shown, show the message "That didn't work. Please try again.", and make no further request to fill that view until the person acts on it, moves to a view, or the page loads again.

## Branding

- [x] **WEB-BRAND-001**: When a branding variable is not set, the application shall use its default: `BRAND_NAME` `DeedLeague`; `BRAND_TAGLINE` `Track your good deeds and see who is the best`; `BRAND_COLOUR_PRIMARY` `#9B5DE5`; `BRAND_COLOUR_SECONDARY` `#FF8C42`; `BRAND_COLOUR_ACCENT` `#3A86FF`; `BRAND_LOGO_URL` `/brand/logo.svg`.
- [x] **WEB-BRAND-002**: The application shall trim leading and trailing whitespace from every branding variable, and treat a value that is only whitespace as not set.
- [x] **WEB-BRAND-003**: If `BRAND_COLOUR_PRIMARY`, `BRAND_COLOUR_SECONDARY` or `BRAND_COLOUR_ACCENT` is set to anything other than `#` followed by exactly six hexadecimal digits (either case), then the application shall stop at start-up with a message naming that variable.
- [x] **WEB-BRAND-004**: If `BRAND_LOGO_URL` is set to anything other than a path starting with `/` whose second character is neither `/` nor `\`, or an address starting with `https://` that is an absolute URL with a host, then the application shall stop at start-up with a message naming the variable.
- [x] **WEB-BRAND-005**: The page shall show the app name as its document title and as its only `<h1>`.
- [x] **WEB-BRAND-006**: The page shall show the tagline directly after the `<h1>`.
- [x] **WEB-BRAND-007**: The page shall show the logo as an image with empty alternative text, beside the app name everywhere but the landing view and centred above it on the landing view, and declare the logo as its icon (`<link rel="icon">`).
- [x] **WEB-BRAND-008**: The application shall insert the name, tagline, logo and primary colour into the page HTML-escaped, so that markup or quotes in a value are shown literally and never interpreted, and shall replace each placeholder once, never searching an inserted value for further placeholders.
- [x] **WEB-BRAND-009**: While JavaScript is turned off in the browser, the page shall still show the app name, tagline and logo.
- [x] **WEB-BRAND-010**: When a browser requests `/brand.css`, the application shall respond `200` with a `text/css` stylesheet setting `--brand-primary`, `--brand-secondary` and `--brand-accent` on `:root` to the brand colours.
- [x] **WEB-BRAND-011**: `/brand.css` shall set `--brand-primary-ink`, `--brand-secondary-ink` and `--brand-accent-ink` each to `#000000` when black has the higher WCAG contrast ratio against that brand colour, and to `#FFFFFF` otherwise.
- [x] **WEB-BRAND-012**: The page shall set its `theme-color` to the primary colour in the HTML the application serves.
- [x] **WEB-BRAND-013**: When a browser requests `/brand/logo.svg`, the application shall respond `200` with the default logo as `image/svg+xml`.
- [x] **WEB-BRAND-014**: When a browser requests `/` or `/index.html`, the application shall respond with the filled page, in which none of `index.html`'s placeholders is left unfilled.
- [x] **WEB-BRAND-015**: If the logo fails to load, then the page shall hide the logo image, leaving the app name and tagline in place.

## Visual style

- [x] **WEB-STYLE-001**: At a viewport width of 375px, the page shall not scroll horizontally, including when the app name is 40 characters with no spaces.
- [x] **WEB-STYLE-002**: At a viewport wider than 480px, the page shall keep its content in a column at most 480px wide, centred horizontally.
- [x] **WEB-STYLE-003**: The page shall fill the viewport with a gradient running through the primary, accent and secondary colours in that order, under a darkening layer.
- [x] **WEB-STYLE-004**: In every state, and while JavaScript is turned off, the page shall show the logo, the app name and the tagline above the card; while JavaScript is turned off, the message that the app needs JavaScript shall be on the card.
- [x] **WEB-STYLE-005**: The card shall have a translucent dark background, rounded corners, a backdrop blur, and white or near-white text.
- [x] **WEB-STYLE-006**: Where the browser does not support backdrop blur, the card's background shall be at least 90% opaque.
- [x] **WEB-STYLE-007**: The page shall show the `<h1>` and other headings in capitals with the font stack `Anton, Impact, "Arial Narrow Bold", sans-serif`, and body text in the system font.
- [x] **WEB-STYLE-008**: The page shall declare Anton with `font-display: swap`.
- [x] **WEB-STYLE-009**: Each control shall be at least 44px tall, span the card's content width, and have the secondary colour as its background and the secondary colour's ink as its text colour.
- [x] **WEB-STYLE-010**: The profile picture and the initials shall be shown as circles, the initials on the accent colour with the accent colour's ink as their text colour.
- [x] **WEB-STYLE-011**: When a control receives keyboard focus, the page shall show a focus outline at least 2px wide around it.
- [x] **WEB-STYLE-012**: The page shall look the same whether the browser prefers a light or a dark colour scheme.
- [x] **WEB-STYLE-013**: The page shall show the logo in a box 48px tall (96px on the landing view) and no wider than the content column, with the image scaled to fit inside the box without distortion.

## The landing view

The **landing view** is the signed-out state shown at `/`.

- [x] **WEB-LAND-001**: While the landing view is shown, the page shall fill at least the height of the viewport that stays visible while the browser's toolbars are shown, with the logo, the app name and the tagline centred horizontally in the upper part, and the sign-in card at the bottom of that height.
- [x] **WEB-LAND-006**: While the landing view is shown on a viewport too short to hold the hero, the page shall place the sign-in card after the tagline and let the page scroll, never overlapping the logo, the app name or the tagline.
- [x] **WEB-LAND-007**: While the landing view is shown, the page shall show its message area (such as "Sign-in with Facebook didn't complete. Please try again.") directly above the sign-in card.
- [x] **WEB-LAND-002**: While the landing view is shown, the page shall set the app name at least 48px tall, and at least twice the size it has in the compact header.
- [x] **WEB-LAND-003**: While the landing view is shown at a viewport 375px wide and at most 900px tall, the **Sign in with Facebook** link shall be fully visible without scrolling.
- [x] **WEB-LAND-004**: While any view other than the landing view is shown (including the signed-in home view, the invitation view, the unavailable state, the checking state while sign-in is being checked, and the page with JavaScript off), the page shall show the compact header, not the hero.
- [x] **WEB-LAND-005**: When the page moves from the landing view to another view, or from another view to the landing view, without reloading, it shall switch between the hero and the compact header.

## States

- [x] **WEB-STATE-001**: When the page loads, it shall request `GET /api/me`.
- [x] **WEB-STATE-002**: While the page is waiting for its `GET /api/me` answer, it shall show the checking state: the text "Checking sign-in…".
- [x] **WEB-STATE-003**: When `GET /api/me` answers `200`, the page shall show the signed-in state: "Signed in as" followed by the display name, the profile picture, and a **Sign out** button.
- [x] **WEB-STATE-004**: When `GET /api/me` answers `401`, the page shall show the signed-out state: a **Sign in with Facebook** link to `/oauth2/authorization/facebook`.
- [x] **WEB-STATE-005**: When `GET /api/me` answers any status other than `200` or `401`, or the request fails, the page shall show the unavailable state: a message that the app could not be reached and a **Try again** button.
- [x] **WEB-STATE-006**: When **Try again** is pressed, the page shall request `GET /api/me` again and show the state for its answer.
- [x] **WEB-STATE-007**: While a `GET /api/me` request started by **Try again** is in flight, the page shall keep **Try again** disabled.
- [x] **WEB-STATE-008**: The page shall show exactly one of its four states at any time.
- [x] **WEB-STATE-010**: If no answer to a `GET /api/me` request arrives within 10 seconds, then the page shall show the unavailable state.
- [x] **WEB-STATE-011**: If `GET /api/me` answers `200` with a body that is not a JSON object holding a text `displayName`, then the page shall show the unavailable state.
- [x] **WEB-STATE-009**: When the browser shows the page from its back/forward cache, the page shall request `GET /api/me` again and show the state for its answer.

## The signed-in person

- [x] **WEB-USER-001**: The page shall insert the signed-in person's display name as text, so that markup in a name is shown literally and never interpreted.
- [x] **WEB-USER-002**: The page shall give the profile picture the display name as its alternative text.
- [x] **WEB-USER-003**: If the signed-in person's `pictureUrl` is null, or their picture fails to load, then the page shall show their initials in place of the picture.
- [x] **WEB-USER-004**: The page shall form a person's initials from the first whole user-perceived character of each of the first two words of the display name, each uppercased, where words are separated by runs of whitespace and leading or trailing whitespace is ignored (`sam jones` gives `SJ`; `Émile` gives `É`; `Facebook user` gives `FU`).

## Sign-in outcome

- [x] **WEB-OUTCOME-001**: When the page is opened with `signin=failed` in its query string, it shall show the message "Sign-in with Facebook didn't complete. Please try again." together with the state for its `GET /api/me` answer.
- [x] **WEB-OUTCOME-002**: When the page has shown the sign-in failure message, it shall remove the query string from the address bar without reloading the page.

## Signing out

- [x] **WEB-SIGNOUT-001**: When **Sign out** is pressed, the page shall send `POST /api/sign-out` with the `X-XSRF-TOKEN` header set to the current value of the `XSRF-TOKEN` cookie.
- [x] **WEB-SIGNOUT-002**: When `POST /api/sign-out` answers `204`, the page shall show the signed-out state without requesting `GET /api/me` again.
- [x] **WEB-SIGNOUT-003**: When the first `POST /api/sign-out` of a sign-out answers `403`, the page shall request `GET /api/me` and, if that answers `200`, send `POST /api/sign-out` once more with the token from the refreshed `XSRF-TOKEN` cookie.
- [x] **WEB-SIGNOUT-006**: When the `GET /api/me` requested after a `403` sign-out answer itself answers `401`, the page shall show the signed-out state without sending `POST /api/sign-out` again.
- [x] **WEB-SIGNOUT-004**: If a sign-out ends without a `204` answer (including after the single retry), then the page shall show the message "Sign-out didn't work. Please try again." and stay in the signed-in state.
- [x] **WEB-SIGNOUT-005**: While a sign-out is in flight, the page shall keep **Sign out** disabled.

## Accessibility

- [x] **WEB-A11Y-001**: The page shall render **Sign in with Facebook** as an `<a>` element, and **Sign out** and **Try again** as `<button>` elements.
- [x] **WEB-A11Y-002**: The page shall show the sign-in failure, unavailable and sign-out failure messages inside an element with `aria-live="polite"`.

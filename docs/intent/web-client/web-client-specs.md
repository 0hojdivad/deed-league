# Web client — EARS Specs

Design: [web-client-design.md](web-client-design.md)

"The page" means the web client's page served at `/` (`index.html` with its script `app.js`), as
the browser shows it. "The application" means the DeedLeague Spring Boot application. The page's
four states are **checking**, **signed in**, **signed out** and **unavailable**, as the design
describes them.

## Serving the page

- [x] **WEB-PAGE-001**: When a browser requests `/`, the application shall respond `200` with the web client's `index.html`.
- [x] **WEB-PAGE-002**: The application shall serve `/`, `/index.html` and `/app.js` with the header `Cache-Control: no-cache`.
- [x] **WEB-PAGE-003**: The page shall set its viewport to the device width with an initial scale of 1.
- [x] **WEB-PAGE-004**: The page shall fetch no resource (script, stylesheet, font, image or API request) from any origin other than its own, apart from the signed-in person's profile picture; following the **Sign in with Facebook** link is navigation, not a fetched resource.
- [x] **WEB-PAGE-005**: While JavaScript is turned off in the browser, the page shall show a message saying that the app needs JavaScript.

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

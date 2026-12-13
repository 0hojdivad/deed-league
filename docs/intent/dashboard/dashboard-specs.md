# Dashboard — EARS Specs

Design: [dashboard-design.md](dashboard-design.md)

"The application" means the DeedLeague Spring Boot application. "A person" is a signed-in user; a
user as the API shows it is `{"id", "displayName", "pictureUrl"}`. A **counted deed** for a request is
a deed whose status is `confirmed` (an open removal request does not change that) and, when the
request gives `from`, which happened on or after that day. A deed's **doer** did it for its
**recipient**. The **dashboard** is the home view at `/` while the person is signed in. "The
balance wording" is the friends view's: "You're *N* ahead", "*Name* is *N* ahead" or "All square".

## API

- [x] **DASH-API-001**: When a person requests `GET /api/dashboard`, the application shall respond `200` with `totals`, `spouse` and `groups`, counting deeds of every day.
- [x] **DASH-API-002**: When `GET /api/dashboard` gives `from` as a real calendar date written `YYYY-MM-DD`, the application shall count only deeds that happened on or after that day, in every part of the answer.
- [x] **DASH-API-003**: If `GET /api/dashboard` gives `from` that is not a real calendar date written `YYYY-MM-DD`, then the application shall respond `400` with error `invalid_range`.
- [x] **DASH-API-004**: The application shall count in the dashboard only counted deeds, never pending, declined, withdrawn or removed ones.
- [x] **DASH-API-005**: The application shall count couple's deeds in `totals` and `spouse` like any other deed.

## Totals

- [x] **DASH-TOT-001**: The application shall give `totals` as `pointsGiven` and `deedsGiven` (the total points and the number of counted deeds the person did) and `pointsReceived` and `deedsReceived` (the same for counted deeds done for the person).

## Spouse

- [x] **DASH-SPOUSE-001**: While the person is in no spouse group, the application shall give `spouse` as null.
- [x] **DASH-SPOUSE-002**: While the person is in a spouse group, the application shall give `spouse` with `partner` (a user), `mine` (the total points of counted deeds the person did for the partner) and `theirs` (the total points of counted deeds the partner did for the person), whenever those deeds were confirmed.
- [x] **DASH-SPOUSE-003**: The application shall give in `spouse.line` one entry for each day on which counted deeds between the two partners happened, in date order, each with `day` (`YYYY-MM-DD`) and `balance`: the person's points minus the partner's, over the counted deeds between them up to the end of that day, so that only deeds in the range count and the balance starts from zero at the range's first day.

## Groups

- [x] **DASH-GRP-001**: The application shall give in `groups` one entry for each friends group the person is in, by name ignoring letter case and then by ID, each with `id`, `name`, `memberCount`, `top` and `me`, and no entry for a spouse group.
- [x] **DASH-GRP-002**: The application shall give each group's `top` as the first three rows (fewer in a smaller group) of the group's leaderboard for the same `from`, each row as the leaderboard gives it (`rank`, `member`, `points`, `deeds`).
- [x] **DASH-GRP-003**: The application shall give each group's `me` as the person's own leaderboard row when it is not among `top`, and null when it is.

## The dashboard page

- [x] **DASH-UI-001**: While the person is signed in, the home view shall show, below the **Deeds**, **Friends** and **Groups** links, a date range picker with **All time**, **Last year**, **Last month** and **Last week**, then the totals, then the spouse section (only while `spouse` is not null), then the groups section, then the achievements section.
- [x] **DASH-UI-002**: When the dashboard opens, the page shall choose **All time** and ask for `GET /api/dashboard` without `from`.
- [x] **DASH-UI-003**: When a range other than **All time** is chosen, the page shall ask for `GET /api/dashboard` with `from` set to the day 364, 29 or 6 days before today in the browser's time zone, for the last year, month or week, and redraw every section from the answer; choosing **All time** again shall ask without `from`.
- [x] **DASH-UI-004**: The totals shall show two donuts side by side, points and deeds, each a ring split into a given arc and a received arc in proportion to the two figures, given in the brand's secondary colour and received in its accent colour, with "*N* given · *M* received" in its middle.
- [x] **DASH-UI-005**: If both of a donut's figures are zero (a totals donut or the spouse donut), then the page shall draw its ring empty, with "No deeds yet" in its middle.
- [x] **DASH-UI-006**: The spouse section shall show the partner's display name, a donut of `mine` (the brand's secondary colour) against `theirs` (its accent colour), and below it the balance wording for the partner.
- [x] **DASH-UI-007**: The spouse section shall show the running balance as a line from zero at the range's first day (for **All time**, the first entry's day) through each `line` entry and on, flat, to today, with a dashed line at zero, and that first day and today labelled.
- [x] **DASH-UI-008**: If `spouse.line` is empty, then the page shall draw the line flat at zero, with no day labels, and say "No deeds between you in this range".
- [x] **DASH-UI-009**: The groups section shall show one card per entry in `groups`, with the group's name linking to `/groups/<id>`, then each `top` row's rank, picture (left out when the member has none or it fails to load), display name and points, then, when `me` is not null, a gap and the person's own row.
- [x] **DASH-UI-010**: If `groups` is empty, then the groups section shall say "You're not in any groups yet" with a link to `/groups`.
- [x] **DASH-UI-011**: Each chart shall have a text alternative giving its figures: "Points: *N* given, *M* received", "Deeds: *N* given, *M* received", "Points with *Name*: you *N*, *Name* *M*", and for the line "Running balance with *Name*:" followed by the balance wording.
- [x] **DASH-UI-012**: When the dashboard opens and whenever the range changes, the page shall animate each donut's arcs growing from nothing and the line drawing from left to right over about 0.8 seconds, unless the browser asks for reduced motion, in which case they shall appear at once.
- [x] **DASH-UI-013**: At a viewport 375 pixels wide, the two totals donuts shall sit side by side without the page scrolling sideways.
- [x] **DASH-UI-014**: The dashboard shall insert every display name and group name as text, never as HTML.
- [x] **DASH-UI-015**: If `GET /api/dashboard` fails or answers other than `200` while the person is signed in, then the home view shall keep the person's name, links and **Sign out**, say "That didn't work. Please try again.", and not ask again until the range changes or the view is opened again.
- [x] **DASH-UI-016**: The dashboard shall write every figure as plain digits, with no thousands separator.

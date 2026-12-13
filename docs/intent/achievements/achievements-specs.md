# Achievements — EARS Specs

Design: [achievements-design.md](achievements-design.md)

"The application" means the DeedLeague Spring Boot application. "A person" is a signed-in user. A
**counted deed** is a deed whose status is `confirmed` (an open removal request does not change that);
a deed's **doer** did it for its **recipient**, and it counts by the day it happened. A **week** runs
Monday to Sunday. "Today" for the application is its UTC date. Every `/api` request here requires
sign-in and uses the platform's error shape.

## The catalogue

- [x] **ACH-CAT-001**: The application shall have exactly these 14 achievements, in this order, each with its key, name, emoji and description: `first-good-deed` First good deed 🌱 "Do your first good deed"; `first-thanks` First thanks 💌 "Receive your first good deed"; `helping-hand` Helping hand 🤝 "Give 100 points"; `good-egg` Good egg 🥚 "Give 500 points"; `legend` Legend 🏆 "Give 1000 points"; `regular` Regular ⭐ "Do 10 good deeds"; `stalwart` Stalwart 💪 "Do 50 good deeds"; `centurion` Centurion 💯 "Do 100 good deeds"; `on-a-roll` On a roll 🔥 "Do a good deed every week for 4 weeks"; `unstoppable` Unstoppable 🚀 "Do a good deed every week for 12 weeks"; `spreading-kindness` Spreading kindness 🌈 "Do good deeds for 5 different people"; `big-hearted` Big-hearted ❤️ "Do a single good deed worth 100 points"; `top-of-the-table` Top of the table 👑 "Come top of a group's table for a month"; `sweethearts` Sweethearts 💞 "Do 10 good deeds for your partner".

## Qualifying

- [x] **ACH-EARN-001**: The application shall qualify a person for `first-good-deed` while they are the doer of at least one counted deed, and for `first-thanks` while they are the recipient of at least one.
- [x] **ACH-EARN-002**: The application shall qualify a person for `helping-hand`, `good-egg` and `legend` while the points of the counted deeds they did total at least 100, 500 and 1000.
- [x] **ACH-EARN-003**: The application shall qualify a person for `regular`, `stalwart` and `centurion` while they did at least 10, 50 and 100 counted deeds.
- [x] **ACH-EARN-004**: The application shall qualify a person for `on-a-roll` and `unstoppable` while there are 4 and 12 consecutive weeks, at any time, in each of which a counted deed they did happened.
- [x] **ACH-EARN-005**: The application shall qualify a person for `spreading-kindness` while the counted deeds they did have at least 5 different recipients, whether or not those are still their friends.
- [x] **ACH-EARN-006**: The application shall qualify a person for `big-hearted` while they did a counted deed worth 100 points.
- [x] **ACH-EARN-007**: The application shall qualify a person for `top-of-the-table` while, for some calendar month that ended before today's month began and some friends group of 3 or more current members that includes them, they have the most points (alone or tied) and more than zero, counting that group's leaderboard deeds (confirmed, between current members, not couple's deeds) that happened in that month.
- [x] **ACH-EARN-008**: The application shall qualify a person for `sweethearts` while they did at least 10 counted deeds that are couple's deeds.

## Earning

- [x] **ACH-REC-001**: When a person requests `GET /api/achievements`, the application shall first record, as earned at that moment and not yet seen, every achievement they qualify for and have not earned before.
- [x] **ACH-REC-002**: The application shall never take an earned achievement away, including when the deeds that earned it are later removed or stop counting.
- [x] **ACH-REC-003**: The application shall record each achievement at most once for each person, including when requests to earn it arrive at the same moment.

## API

- [x] **ACH-API-001**: When a person requests `GET /api/achievements`, the application shall respond `200` with all 14 achievements, each with `key`, `name`, `emoji`, `description`, `earnedAt` (when earned, or null), `new` (earned and not yet seen) and `progress`; earned ones first, most recently earned first and, among achievements earned at the same moment, in catalogue order; then the rest in catalogue order.
- [x] **ACH-API-002**: The application shall give `progress` as `{"current", "target"}` for an achievement not yet earned that has a count (points given for `helping-hand`, `good-egg` and `legend`; deeds done for `regular`, `stalwart` and `centurion`; the longest run of weeks for `on-a-roll` and `unstoppable`; different recipients for `spreading-kindness`; couple's deeds done for `sweethearts`), and null for an earned achievement and for `first-good-deed`, `first-thanks`, `big-hearted` and `top-of-the-table`; `current` is always below `target`, since an achievement the person qualifies for is earned before the answer is given.
- [x] **ACH-API-003**: When a person requests `POST /api/achievements/seen` with `{"keys": [...]}`, the application shall mark as seen those of the named achievements the person has earned, leave every other achievement as it was, ignore keys that are not earned or not achievements, and respond `204`.
- [x] **ACH-API-004**: The application shall show a person's achievements only to that person, in no answer about anyone else.

## The dashboard section

- [x] **ACH-UI-001**: The dashboard's achievements section shall have the heading "Achievements · *N* of 14", with *N* the number earned, and one tile per achievement in the order `GET /api/achievements` gives.
- [x] **ACH-UI-002**: An earned tile shall show the emoji, the name, the description and "Earned *YYYY-MM-DD*" (the day in the browser's time zone), and "New!" while the achievement is new.
- [x] **ACH-UI-003**: A tile not yet earned shall be shown greyed, with the name and the description and, when `progress` is not null, "*current* of *target*" followed by "points", "deeds", "weeks", "people" or "deeds" for `helping-hand`/`good-egg`/`legend`, `regular`/`stalwart`/`centurion`, `on-a-roll`/`unstoppable`, `spreading-kindness` and `sweethearts`.
- [x] **ACH-UI-004**: When the dashboard has shown at least one new achievement, the page shall request `POST /api/achievements/seen` once, with the keys of the new achievements it showed.
- [x] **ACH-UI-005**: When the dashboard's range changes, the page shall leave the achievements section as it is, without asking for the achievements again.
- [x] **ACH-UI-006**: If `GET /api/achievements` fails or answers other than `200`, then the achievements section shall say "Achievements couldn't be loaded.", the dashboard's other sections shall show as usual, and the page shall not ask for the achievements again until the dashboard is opened again.
- [x] **ACH-UI-007**: Each tile's emoji shall be hidden from screen readers, which read the name, description and status instead.

## Data

- [x] **ACH-DATA-001**: The application shall create the `achievements` table (person, key, when earned, when seen) in a new Flyway migration, leaving earlier migrations unchanged.

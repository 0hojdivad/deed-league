---
parent: high-level-design
prefix: ACH
---

# Achievements

## Context and Design Philosophy

**Achievements** are badges a person earns from patterns in their confirmed deeds: their first deed,
giving milestones, keeping going week after week, helping many people, and coming top of a group.
They add a little celebration to the score, in keeping with *playful over precise*.

Three principles:

- **Earned for good.** Once earned, an achievement is never taken away, even if a deed behind it is
  later removed by agreement. A badge is a moment worth keeping, not a running total.
- **Seen only by the person.** Achievements appear only to the person who earned them, on their own
  dashboard. They reveal nothing about anyone's deeds to anyone else, keeping *private by default*.
- **Worked out from deeds.** Nothing is recorded by hand: the app works out what a person has
  qualified for from the deeds and groups already there, and records the moment it first notices.

## What counts

As everywhere, only **confirmed** deeds count (including those with an open removal request), never
pending, declined, withdrawn or removed ones. Deeds the person **did** count unless an achievement
says otherwise. A deed counts by the day it happened.

## The achievements

| Achievement | Emoji | Earned for |
|---|---|---|
| First good deed | 🌱 | A first confirmed deed done |
| First thanks | 💌 | A first confirmed deed done for the person |
| Helping hand | 🤝 | 100 points given |
| Good egg | 🥚 | 500 points given |
| Legend | 🏆 | 1000 points given |
| Regular | ⭐ | 10 deeds done |
| Stalwart | 💪 | 50 deeds done |
| Centurion | 💯 | 100 deeds done |
| On a roll | 🔥 | A deed done in each of 4 calendar weeks in a row |
| Unstoppable | 🚀 | A deed done in each of 12 calendar weeks in a row |
| Spreading kindness | 🌈 | Deeds done for 5 different people |
| Big-hearted | ❤️ | One deed done worth 100 points |
| Top of the table | 👑 | First on a friends group's leaderboard for a calendar month |
| Sweethearts | 💞 | 10 couple's deeds done for one's partner |

Details:

- **Weeks** run Monday to Sunday. A week counts when at least one deed the person did happened in it.
  A run of weeks can be at any time, not only up to now.
- **Top of the table** looks at each calendar month that has ended, by the day deeds happened. The
  person must have been first (alone or tied) with more than zero points on the leaderboard of a
  friends group of three or more current members, counting that group's deeds in that month, as the
  leaderboard counts them (see the groups design).
- **Sweethearts** counts couple's deeds the person did, so it stays earned whatever later happens to
  the spouse group.

The names and descriptions are part of the app, not branding.

## Earning

The app checks what a person qualifies for whenever their achievements are asked for, which the
dashboard does each time it opens. Any achievement they qualify for and have not yet earned is
recorded then, with that moment as when it was earned. So everything a person did before
achievements existed counts too, and an achievement whose deeds were removed before the person next
looked is not earned.

A newly earned achievement is **new** until the person has seen it: the dashboard shows it marked
"New!" the first time, then tells the app which ones it showed, so one earned meanwhile on another
device stays new until it too has been shown.

## The dashboard section

Below the groups, an **Achievements** section shows every achievement as a tile:

- **Earned**: the emoji, the name, what it was for, and the day it was earned; marked "New!" until
  seen.
- **Not yet earned**: greyed, with the name, what it is for, and progress where there is a count
  ("320 of 500 points", "3 of 5 people", "2 of 4 weeks"); the firsts, Big-hearted and Top of the table
  show no progress.

Earned tiles come first, most recently earned first, then the rest in the table's order. The section
heading says how many are earned ("Achievements · 5 of 14"). The section ignores the dashboard's date
range: achievements are for all time.

## API

All under `/api`, signed in, with the platform's error shape.

| Request | Does |
|---|---|
| `GET /api/achievements` | Checks for newly earned achievements, records them, and answers every achievement, in display order. |
| `POST /api/achievements/seen` `{"keys": [...]}` | Marks those of the person's earned achievements as seen. `204`. |

An achievement appears as:

```json
{"key": "good-egg", "name": "Good egg", "emoji": "🥚", "description": "Give 500 points",
 "earnedAt": "2026-12-01T09:30:00Z", "new": true, "progress": {"current": 320, "target": 500}}
```

`earnedAt` is null and `new` false when not yet earned; `progress` is null for an earned achievement
and for those without a count.

## Data

`achievements`: the person, the achievement's key, when it was earned and when it was seen (null
until then); one row per person per achievement. Created by a new Flyway migration. What a person
qualifies for is worked out when asked, not stored.

## Dependencies on other components

- **Deeds.** Reads confirmed deeds: doer, recipient, points, the day it happened, and whether it is a
  couple's deed.
- **Groups.** Reads friends groups, their current members and leaderboards, for Top of the table.
- **Dashboard.** Shows the achievements section and marks new ones seen.
- **Accounts (development sign-in).** Removing test people deletes their achievements too.

## Decisions & Alternatives

| Decision | Chosen | Alternatives Considered | Rationale |
|---|---|---|---|
| Catalogue | 14 achievements: firsts, giving milestones, streaks, variety, groups and couples | A small set of six; achievements for receiving | Enough to discover over months without a long list; giving is what the app celebrates, so only First thanks is about receiving. |
| Losing an achievement | Never, once earned | Recalculated from current deeds | Losing a badge feels bad, and a deed removed by agreement is a correction, not a punishment. |
| Who sees them | Only the person | Friends; group members too | Private by default: achievements summarise deeds with many people, some of whom the viewer may not know. |
| Streak weeks | Calendar weeks, Monday to Sunday, by the day a deed happened | Rolling seven-day gaps | Matches how people think of "every week" and is easy to explain. |
| When earned | Checked and recorded when the person's achievements are asked for | Checked whenever a deed is confirmed; a nightly job | Covers every way deeds and groups change (including past deeds and late-logged ones) with no hooks in other components and no background job. |
| Top of the table | Completed calendar months, groups of three or more, first with more than zero points, ties included | Rolling 30 days; any group size | A finished month is a clear contest; two-person groups and empty tables would make it trivial. |
| Locked achievements | Shown greyed with progress | Hidden until earned | Progress gives people something to aim for. |
| When a month's Top of the table is decided | As soon as the month ends | Once deeds can no longer be logged for it, 31 days later | The badge arrives while the month is fresh. A deed logged late cannot take it away but can let someone else draw level or overtake, so two people may both be crowned for a month; that suits a playful badge better than a month's wait. |
| Recording on a read | `GET /api/achievements` records what the person now qualifies for | A separate `POST` to check | Recording only what is already true of the person's deeds is safe to repeat and to trigger from anywhere, so it needs no CSRF token, and the dashboard needs one request instead of two. |

## Open Questions & Future Decisions

### Deferred

1. **Showing achievements to others.** For example, a badge beside names on group leaderboards, if
   people ask for it.
2. **Group achievements.** Achievements for a group as a whole (see the groups design).
3. **More achievements.** New ones can be added later; everyone who already qualifies earns them
   when they next look.

## References

- [High-level design](../../high-level-design.md)
- [Deeds design](../deeds/deeds-design.md)
- [Groups design](../groups/groups-design.md)
- [Dashboard design](../dashboard/dashboard-design.md)

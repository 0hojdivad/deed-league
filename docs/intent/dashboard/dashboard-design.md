---
parent: high-level-design
prefix: DASH
---

# Dashboard

## Context and Design Philosophy

The **dashboard** is the signed-in person's home view at `/`: the first thing they see, showing where
they stand. It keeps what the home view already had (who is signed in, **Sign out**, and the
**Deeds**, **Friends** and **Groups** links) and adds four sections:

- **Totals**: what the person has given and received, in points and in deeds.
- **Spouse**: for someone in a spouse group, the balance with their partner and how it got there.
- **Groups**: how the person is doing in each of their friends groups.
- **Achievements**: the badges the person has earned and those still to come (see the achievements
  design).

The dashboard changes no deed, friendship or group; it only tells the achievements component which
newly earned achievements the person has now seen. It shows the person their own
deeds' totals, their partner's balance with them, and group standings that every member of those
groups can already see, so it reveals nothing new to anyone. In keeping with *playful over
precise*, its charts are simple and lively rather than detailed.

## The date range

One **date range** picker applies to every section: **All time** (chosen whenever the dashboard
opens, whatever was chosen on a group's view),
**Last year**, **Last month** and **Last week**. As on a group's view, ranges are rolling and end
today: the last week is today and the 6 days before, the last month today and the 29 days before,
the last year today and the 364 days before, where today is the person's own date as their browser
gives it. A deed counts by the day it happened.

## What counts

Every number on the dashboard counts confirmed deeds only, including those with an open removal
request, never removed ones, and only deeds that happened on or after the range's first day. The
person's own totals and the spouse section count couple's deeds like any other; only friends-group
leaderboards leave them out (see the groups design).

## Totals

Two **donuts** sit side by side:

| Donut | Given | Received |
|---|---|---|
| Points | Points of deeds the person did | Points of deeds done for them |
| Deeds | Number of deeds the person did | Number of deeds done for them |

Each donut is a ring split into two arcs in proportion, given in the brand's secondary colour and
received in its accent colour, with the two figures in the middle ("120 given · 85 received"),
written as plain digits like every figure in the app. When both are zero the ring is drawn empty and
the middle says "No deeds yet"; the same holds for the spouse donut.

## Spouse

Shown only while the person is in a spouse group, under their partner's name:

- **A donut** of the person's points against their partner's: the points of deeds each did for the
  other in the range, worded below as in the friends view ("You're 12 ahead", "Sam is 30 ahead",
  "All square").
- **A running balance line**: how far ahead the person was (their points minus their partner's) over
  the range. It starts at zero at the range's first day (for all time, the first day a deed between
  the two happened) and steps at the end of each day on which deeds happened, so its last point is the
  donut's difference, then runs on flat to today. A dashed line marks zero; above it the person is
  ahead, below it their partner. The range's first day and today are labelled. With no deeds between
  them in the range, the line stays at zero with no day labels and says "No deeds between you in this
  range".

## Groups

One card per friends group the person is in, in name order ignoring letter case, each with the
group's name linking to its view and, from the group's leaderboard for the range (see the groups
design):

- the first three rows: rank, picture (left out when there is none or it fails to load), display
  name and points;
- the person's own row, after a gap, when they are not among the first three.

Someone in no friends group sees "You're not in any groups yet" with a link to `/groups`.

## Achievements

Below the groups, the achievements section from the achievements design: every achievement as a tile,
earned ones marked "New!" the first time they are shown. It is for all time, so the date range does
not change it. Once it has been shown, the dashboard tells the app the new ones have been seen.

If the dashboard's request fails, the home view keeps the person's name, links and **Sign out**, and
says "That didn't work. Please try again." rather than asking again in a loop.

## Charts

Charts are inline SVG drawn by the page's own script; there is no chart library. Each donut's arcs
grow from nothing to their size, and the line draws from left to right, over about 0.8 seconds when
the dashboard opens and whenever the range changes; for people whose system asks for reduced motion
they appear at once. Every chart has a text alternative giving its figures, so a screen reader
announces "Points: 120 given, 85 received" rather than a picture. At phone width (about 375px) the two
totals donuts fit side by side.

## API

`GET /api/dashboard?from=YYYY-MM-DD`, signed in; without `from`, all time. A `from` that is not a
real date written `YYYY-MM-DD` gives `400 invalid_range`.

```json
{
  "totals": {"pointsGiven": 120, "pointsReceived": 85, "deedsGiven": 9, "deedsReceived": 7},
  "spouse": {
    "partner": {"id": 4, "displayName": "Sam Jones", "pictureUrl": null},
    "mine": 40, "theirs": 28,
    "line": [{"day": "2026-11-20", "balance": 5}, {"day": "2026-11-27", "balance": 12}]
  },
  "groups": [
    {"id": 7, "name": "Book Club", "memberCount": 6,
     "top": [{"rank": 1, "member": {"id": 9, "displayName": "Ann", "pictureUrl": null}, "points": 50, "deeds": 4}],
     "me": {"rank": 4, "member": {"id": 3, "displayName": "Dave", "pictureUrl": null}, "points": 12, "deeds": 1}}
  ]
}
```

`spouse` is null for someone not in a spouse group. `line` has one entry for each day on which deeds
between the two happened in the range, in date order, with the running balance at the end of that
day. In each group, `top` is the first three leaderboard rows, and `me` is the person's own row, or
null when it is among them.

## Pages

The dashboard is the web client's signed-in state at `/` (see the web-client design). Its range picker
is a row of four buttons, as on a group's view.

## Dependencies on other components

- **Deeds.** Totals and the spouse section read confirmed deeds (doer, recipient, points, the day it
  happened); the balance wording is the deeds component's.
- **Groups.** The spouse partner, the person's friends groups, and each group's leaderboard for the
  range.
- **Achievements.** The achievements, earned and not yet earned, and marking new ones seen.
- **Web client.** The dashboard replaces the signed-in home view's body, keeping its sign-in details,
  links and **Sign out**. The page may load the profile pictures of the people it shows.

## Decisions & Alternatives

| Decision | Chosen | Alternatives Considered | Rationale |
|---|---|---|---|
| Totals donuts | Two side by side: points and deeds | One donut with a points/deeds toggle | Both balances at a glance; a toggle hides half of it behind a tap. |
| Running balance start | Zero at the range's first day | Carrying in the balance from before the range | The line then ends at the donut's difference for the same range, so the two charts agree. |
| Groups section | First three plus the person's own row | Full leaderboards; only the person's rank | Short enough for 20 groups, while still showing whom to catch. The full table is one tap away. |
| Couple's deeds in totals | Counted | Left out, as on leaderboards | They are left off friends-group leaderboards so couples don't dominate them; the person's own giving and receiving includes everything. |
| One API request | `GET /api/dashboard` for everything | The existing deeds, balances and leaderboard requests | One request per range change instead of up to 23; the server already has all the data. |
| Charts | Inline SVG drawn by the page's script | A chart library such as Chart.js | Two donuts and a line need little code, and adding no dependency keeps the page loading only its own files. |
| Others' pictures | Loaded from Facebook, like the person's own | Initials only for everyone else | Faces make a leaderboard friendlier; the groups view already shows them. |

## Open Questions & Future Decisions

### Deferred

1. **Per-friend breakdown.** Tapping a donut to see whom the points were given to or received from.

## References

- [High-level design](../../high-level-design.md)
- [Groups design](../groups/groups-design.md)
- [Deeds design](../deeds/deeds-design.md)
- [Web client design](../web-client/web-client-design.md)

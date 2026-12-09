---
parent: high-level-design
prefix: DEED
---

# Deeds

## Context and Design Philosophy

A deed is the heart of DeedLeague: something one friend did for another, worth some points. This
component covers recording deeds, the agreement between the two people that makes a deed count
(including haggling over its points), removing a confirmed deed, deeds with someone who is not on
DeedLeague yet, the points guide, and the balance between two friends. Groups, leaderboards and
achievements read confirmed deeds; they are designed in their own components.

Three principles shape it, from the high-level tenets:

- **Nothing counts until both agree.** A deed counts only once both people have agreed to it, at
  the same points; removing it needs both too.
- **One person acts at a time.** A pending deed is always waiting on exactly one of the two people,
  and only they can move it on (apart from the creator withdrawing it).
- **Private by default.** A deed is visible only to its two people. Groups show totals, not deeds.

## A deed

| Part | Meaning |
|---|---|
| Creator | The person who recorded it: either the doer or the recipient. |
| Other person | The other side: one of the creator's friends, or someone invited by a deed invitation. |
| Doer and recipient | Who did the deed for whom. The creator says which side they are on. |
| Description | What was done, as plain text on one line: 1 to 140 characters after trimming. |
| Points | A whole number from 1 to 100. |
| Day it happened | A calendar date, from 30 days before today up to today. Defaults to today. |
| Status | `pending`, `confirmed`, `declined`, `withdrawn` or `removed`. |
| Waiting on | While pending: which of the two people must act next. |
| Changes | How many times the points have been changed (0 to 3). |

"Today" is the person's own date, as their browser gives it. The server accepts a day from 31 days
before its own UTC date up to one day after it, which allows for every time zone.

## Agreeing on a deed

```mermaid
stateDiagram-v2
    [*] --> pending: recorded (waiting on the other person)
    pending --> pending: the person waited on changes the points (up to 3 changes in all); now waiting on the other
    pending --> confirmed: the person waited on confirms
    pending --> declined: the person waited on declines
    pending --> withdrawn: the creator withdraws, while it waits on the other person
    pending --> withdrawn: the friendship ends, or the deed invitation expires unanswered
    confirmed --> removed: one asks to remove it, and the other agrees
```

- A new deed is pending, **waiting on the other person**.
- The person a pending deed waits on can **confirm** it (it counts, at its current points),
  **decline** it (it never counts), or **change its points** to a different value from 1 to 100
(a "change" to the same points is refused).
  Changing the points makes it wait on the other person, who has the same three choices.
- After **three changes in all**, the person it then waits on can only confirm or decline.
- While a deed waits on the other person, its creator can **withdraw** it.
- Confirmed, declined, withdrawn and removed are final, apart from removing a confirmed deed.

Each action applies only if the deed is still in the state the person saw: if the other person has
acted in the meantime, the action is refused and the page says "That deed has changed. Here it is
as it is now." and shows the deeds as they now are.

### Removing a confirmed deed

Either person can **ask to remove** a confirmed deed. The other person then **agrees** (the deed
becomes `removed` and stops counting) or **refuses** (it stays confirmed). The asker can **cancel**
the request. While a removal is asked for, the deed still counts. Only one request can be open at a
time, and a refused request can be asked for again.

## Deeds with someone not yet on DeedLeague

The creator can record a deed with someone who is not on DeedLeague, giving their name as the
creator knows them (1 to 60 characters on one line, shown only to the creator). The deed is pending, waiting on
that person, and the friends component makes a **deed invitation** for it. The creator gets the
invitation link to share, and can see it again on the deed for as long as it works. Accepting the
invitation and withdrawing the deed never interleave: whichever happens first wins, and the other
then applies to what it left.

When the invited person accepts the invitation (see the friends design), they become the deed's
other person and the deed waits on them as usual. The name the creator typed is then no longer
shown; the person's display name is.

If the creator withdraws the deed, its invitation is cancelled. If the invitation expires (30 days)
unanswered, the deed becomes withdrawn.

### A couple's deed

When a deed is confirmed, it records whether its two people share a spouse group at that moment.
Such a deed is a **couple's deed** for good (see the groups design); it is otherwise like any other
deed and still counts towards the balance between the two.

## When a friendship ends

When two people stop being friends, every pending deed between them becomes withdrawn. Confirmed
deeds stay confirmed and keep counting towards leaderboards and achievements. The balance between
the two is not shown while they are not friends, and returns, with the same deeds, if they become
friends again. A confirmed deed between people who are not friends cannot have a removal asked
for; an open removal request is cancelled when the friendship ends.

## The points guide

Next to the points, the page shows a light-hearted guide so that people's points stay comparable.
There are two guides, and the page shows only the one that fits the deed: the **spouse guide** for a
deed between two people who share a spouse group, and the **friends guide** for every other deed.

### Friends guide

| Points | For example |
|---|---|
| 1 | Buying a coffee |
| 5 | Lending a phone charger for the day |
| 10 | Picking up shopping |
| 20 | Cooking dinner |
| 30 | A lift to the airport |
| 50 | Helping move house |
| 75 | Looking after the pets for a week |
| 100 | Being there for someone through a really tough time |

### Spouse guide

| Points | For example |
|---|---|
| 1 | Making a cup of tea |
| 5 | Taking the bins out without being asked |
| 10 | Doing the washing-up when it was their turn |
| 20 | Cooking a special dinner |
| 30 | Breakfast in bed |
| 50 | Assembling the flat-pack wardrobe |
| 75 | Planning a surprise date night |
| 100 | Letting them go on a weekend away with friends |

The examples avoid anything that could read as making light of illness, loss or the body. Whether
the other person is the person's partner in a spouse group comes from the groups component
(`GET /api/spouse`), as it stands when the page asks.

## Balances

The **balance** between two friends is the total points of confirmed deeds each did for the other,
over all time; a deed with an open removal request still counts, a removed one does not. It is shown as who is ahead and by how much ("You're 12 ahead", "Sam is 30 ahead",
"All square"), next to each friend in the friends view.

## API

All under `/api`, signed in, with the platform's error shape. A deed appears as:

```json
{
  "id": 17,
  "with": {"id": 4, "displayName": "Sam Jones", "pictureUrl": null},
  "inviteeName": null,
  "iDidIt": true,
  "description": "Drove Sam to the airport",
  "points": 30,
  "happenedOn": "2026-12-01",
  "status": "pending",
  "waitingOnMe": false,
  "changes": 1,
  "iCreatedIt": true,
  "removalAskedBy": null,
  "inviteLink": null
}
```

`with` is null while the other person has not yet joined, and `inviteeName` is then the name the
creator typed (shown to the creator only). `iDidIt` and `iCreatedIt` are from the asking person's
side. `removalAskedBy` is `"me"`, `"them"` or null. `inviteLink` is the working invitation link, for
the creator of a deed with someone not yet joined.

| Request | Does |
|---|---|
| `POST /api/deeds` | Records a deed: `{"friendId"}` or `{"inviteeName"}`, with `iDidIt`, `description`, `points`, `happenedOn`. `201` with the deed. |
| `GET /api/deeds` | The person's deeds: `{"waitingOnMe": [...], "waitingOnThem": [...], "history": [...]}`. Waiting on me: pending deeds waiting on the person, and removal requests from the other person. Waiting on them: pending deeds waiting on the other person or an invitee, and the person's own open removal requests. History: every other deed, most recently changed first, up to 100. |
| `POST /api/deeds/{id}/confirm`, `/decline`, `/withdraw` | The actions above. `200` with the deed. |
| `POST /api/deeds/{id}/points` `{"points"}` | Changes the points. `200` with the deed. |
| `POST /api/deeds/{id}/removal` | Asks to remove a confirmed deed. |
| `POST /api/deeds/{id}/removal/agree` and `/refuse` | Answers a removal request. |
| `DELETE /api/deeds/{id}/removal` | Cancels one's own removal request. |
| `GET /api/balances` | For each friend: `{"friend", "mine", "theirs"}` (points each did for the other). |

Errors: `400 invalid_deed` with a `field` naming the first bad field (`description`, `points`,
`happenedOn`, `inviteeName`, or `with` when both or neither of `friendId` and `inviteeName` are given),
`404 not_friends` (the friend ID is not a friend), `404 no_such_deed` (not one of the person's
deeds), `409 deed_changed` (the deed is not in a state that allows this action by this person).

## Pages

This component owns the **deeds** view at `/deeds`, reached by a **Deeds** link on the home view:

- **Record a deed**: who it was with (a friend, or "someone not on DeedLeague yet" with a name),
  who did it ("I did it" or "They did it"), what was done, the points with the guide beside them, and
  the day (today by default). After recording a deed with someone not yet on DeedLeague, the view
  shows the invitation link with **Share** and **Copy link**.
- **Waiting on you**: each deed with **Confirm**, **Decline** and **Change points** (while changes
  remain), and removal requests with **Agree** and **Refuse**.
- **Waiting on them**: each deed, with **Withdraw** for deeds one created, and the invitation link
  for deeds with someone not yet joined.
- **History**: confirmed and finished deeds, with **Ask to remove** on confirmed ones (or **Cancel
  request** when one is open).

Each balance appears next to the friend in the friends view.

## Limits

A person can have at most 20 pending deeds they created waiting on the same other person (or the
same invitee name); more are refused until some are answered, so nobody can flood a friend with
deeds.

## Data

`deeds`: id, creator, other person (null until an invited person joins), the invitee's name (for a
deed with someone not yet joined), whether the creator did it, description, points, the day it
happened, status, who it waits on, number of changes, who asked for removal, whether it is a
couple's deed, and when it was recorded, decided and removed.

## Dependencies on other components

- **Friends.** Deeds use `DeedInvitations` to make, show again and cancel deed invitations, and
  implement the friends component's `InvitedDeeds` (a deed's summary, and handing a deed over),
  replacing its placeholder. The friends component tells deeds when a friendship ends, so pending
  deeds between the two can be withdrawn; and when a deed invitation expires, so its deed can be.
  The friends view shows each friend's balance.
- **Web client.** The `/deeds` view and the **Deeds** link on the home view.
- **Groups.** Confirming a deed asks groups whether its two people share a spouse group. The deeds
  view asks `GET /api/spouse` to choose the points guide. Leaderboards read confirmed deeds (doer,
  recipient, points, the day it happened, and whether it is a couple's deed).
- **Achievements.** Read confirmed deeds and are designed separately.

## Decisions & Alternatives

| Decision | Chosen | Alternatives Considered | Rationale |
|---|---|---|---|
| Who acts on a pending deed | Only the person it waits on, plus the creator withdrawing | Either person at any time | One clear "whose move is it" avoids two people changing a deed at once. |
| Haggling limit | Three point changes in all, then confirm or decline only | Accept or decline only; unlimited | Playful haggling without a deed bouncing forever. |
| Removing confirmed deeds | Both must agree; no editing | Editing; either alone | Agreement over convenience: what counts was agreed, so un-counting it is too. Editing would re-open agreement on every field; removing and recording again is clearer. |
| When a friendship ends | Pending deeds withdrawn; confirmed deeds keep counting; balance hidden | Everything kept; confirmed deeds stop counting | A leaderboard should not drop points someone earned because of a later falling-out; pending deeds cannot be agreed by people no longer friends. |
| Day it happened | Recorded, up to 30 days back | Only when recorded | A deed logged late should land in the month it happened, for leaderboards. |
| Description length | 1 to 140 characters | Unlimited | A short line suits a phone and keeps lists readable. |
| Points guide | Everyday examples, with a separate guide for couples, showing only the guide that fits the deed | One guide for everyone; both guides side by side; medical examples such as donating an organ | What is a big favour differs between friends and partners; examples about organs or illness could upset people. |
| Pending deed limit | 20 per creator per other person | No limit; a global limit | Stops one person flooding a friend's list, without getting in the way of normal use. |
| Concurrent actions | An action applies only to the deed as the person saw it; otherwise `409` | Last action wins | Two people can act at once from different phones; neither should silently undo the other. |
| Who sees a deed | Only its two people | Group members | Private by default; groups show totals. |

## Open Questions & Future Decisions

### Deferred

1. **Notifications.** Telling people a deed is waiting on them, outside the app.
2. **Pending deeds that wait for ever.** Whether a deed waiting a long time (other than an invitation)
   should expire.
3. **Haggling history. Showing each change of points, rather than only the current points and the
   number of changes.

## References

- [Friends design](../friends/friends-design.md): friendships, deed invitations and `InvitedDeeds`.

---
parent: high-level-design
prefix: GRP
---

# Groups

## Context and Design Philosophy

A **group** is a set of people who compare what they do for each other. This component covers the
two group types, how people join and leave, the owner's invite link, suggestions of whom to invite,
leaderboards, and the spouse points guide.

Groups read confirmed deeds; they never change them. Three principles follow from the high-level
tenets:

- **Everyone agrees to join.** Nobody is put in a group; they accept an invitation, open a link, or
  accept a proposal themselves.
- **Groups show totals, not deeds.** Members see each other's points and deed counts within the
  group, never what the deeds were or who they were with.
- **A group is its own competition.** Its leaderboard counts only deeds between its members.

## Group types

| | Friends group | Spouse group |
|---|---|---|
| For | Any set of people | A couple |
| Members | 1 to 50 | Exactly 2, who are friends |
| Name | Chosen by the owner: 1 to 40 characters after trimming, one line | None; shown as the two display names, "*Sam* & *Alex*" |
| Owner | One member | None |
| Joining | Invitations from members, the owner's invite link, suggestions | A proposal from one partner, accepted by the other |
| Shows | A leaderboard | The balance between the two |
| How many per person | Up to 20 | At most 1 |

## Friends groups

### Creating and running a group

Any signed-in person can create a friends group by giving it a name; they become its owner and only
member. The owner can rename the group, remove a member (after confirming), and manage the invite
link. Any member can leave at any time.

When the owner leaves, the member who joined earliest becomes the owner. When the last member leaves,
the group is deleted, with its invitations, link and dismissed suggestions.

A removed member is not suggested for the group again and cannot use its invite link; only a direct
invitation from a member brings them back.

### Invitations

Any member can invite one of their own DeedLeague friends who is not in the group. The invited
person sees the invitation, with the group's name and who invited them, and **accepts** or
**declines**. Accepting joins the group.

- There is at most one pending invitation per person per group; inviting someone who already has one
  does nothing more.
- Declining is silent to the inviter, and afterwards nobody can invite that person to that group
  until they next join it. They can still join through the owner's link.
- An invitation stays open until it is answered, or is cancelled because the person joined another
  way or the group was deleted. It stays open if the inviter leaves the group or stops being the
  invited person's friend: it invites them to the group, which any member could have done.

### The invite link

A friends group has one **group link**, made the first time the owner asks for it. It works like a
personal link from the friends component: the same `/join/<token>` form, the same derived token,
reusable by any number of people, and stopped and replaced when the owner **resets** it. Ownership
passing to another member passes the link with it.

Opening the group link:

| The visitor | The page shows |
|---|---|
| is not signed in | Who shared it, the group's name, and **Sign in with Facebook to join**, returning to the page afterwards. |
| is signed in and not a member | Who shared it, the group's name, and **Join** and **No thanks**. |
| is already a member | That they are already in the group. |
| was removed from the group, or opened a link that was reset or whose group is gone | That the link no longer works. |

**Join** adds the visitor to the group and also makes them friends with the group's current owner,
unless that owner had removed them as a friend (see the friends design); the owner sharing the link and the visitor
joining are the two agreements, as for a personal link. This lets someone new to DeedLeague start
recording deeds inside the group straight away.

Preview and shared text, with the brand name as the app's name:

| Preview title | Message |
|---|---|
| *Dave* invites you to join *Group name* | Join *Group name* on DeedLeague and see who does the most for each other. |

### Suggestions

A group **suggests** people to invite: people not in the group who are friends with at least two of
its members. Each suggestion is shown only to members who are that person's friends, since only they
can invite them, with how many members they are friends with.

A suggestion is never someone with a pending invitation to the group, someone who declined an
invitation to it, someone removed from it, or someone the member has **dismissed** for that group. A
dismissal hides the suggestion for that member and that group only. Suggestions are ordered by the
number of members they are friends with, then by display name, and at most 20 are shown.

### Group-mates as friend suggestions

People who share a friends group are suggested to each other as friends (source `group`), subject to
the friends component's rules for who is never suggested. Groups are how people meet friends of
friends, and a deed between two members can only be recorded once they are friends.

## Spouse groups

One person **proposes** a spouse group to one of their friends; the other **accepts** or
**declines**. Accepting creates the group with the two of them.

- Neither person can already be in a spouse group, when proposing or when accepting.
- A person can have one outgoing proposal at a time, and can cancel it.
- Declining is silent; the proposer may propose again later.
- Proposing to someone who has already proposed to you accepts their proposal.
- A proposal needs the two to be friends when it is accepted; ending the friendship cancels it.
- When a spouse group is created, every other pending proposal to or from either partner is
  cancelled.

Either partner can **leave** (after confirming), which ends the group for both. Ending the
friendship between the partners also ends it. Nothing else about their deeds changes.

A spouse group has no link, no invitations and no suggestions.

### A couple's deeds

A deed confirmed while its two people share a spouse group is a **couple's deed**. This is recorded
on the deed when it is confirmed and never changes, even after the spouse group ends. A couple's deed
never counts on a friends group's leaderboard. Deeds the two confirmed before forming the spouse
group, or after it ended, count as usual.

### The spouse points guide

While recording a deed with one's current partner, or changing the points of a deed with them, the
deeds view shows the spouse guide (see the deeds design) instead of the friends guide.

## Leaderboards

A friends group's leaderboard lists every current member with:

- **points**: the total points of deeds they did, as doer, for another current member;
- **deeds**: the number of those deeds.

Only confirmed deeds count, including those with an open removal request, and never removed deeds
or couple's deeds. A deed counts whenever it happened, whether before or after its two people joined
the group.

Members are ordered by points, highest first, then by display name ignoring letter case. Members
with equal points share a rank (1, 2, 2, 4).

### Date range

A leaderboard is shown for a **date range**, chosen with the same picker as the dashboard:

| Range | Deeds that happened |
|---|---|
| All time (the default) | On any day |
| Last year | Today and the 364 days before |
| Last month | Today and the 29 days before |
| Last week | Today and the 6 days before |

"Today" is the person's own date, as their browser gives it; the page sends the first day of the
range, and the server counts deeds on or after it.

### The spouse group's view

A spouse group shows the balance between the two partners, as the friends view does ("You're 12
ahead"), over all time and counting all of their confirmed deeds, with the spouse guide below it.
Its charts are on the dashboard.

## Data

- `groups`: id, type (`friends` or `spouse`), name (friends groups), owner (friends groups), when it
  was created.
- `group_members`: group, member, when they joined, and whether it is a spouse group (so a unique
  index can allow one spouse group per person).
- `group_invitations`: group, inviter, invited person, status (`pending`, `accepted`, `declined`,
  `cancelled`), when it was sent and answered.
- `group_removals`: group and removed person, kept until they rejoin by invitation.
- `group_dismissed_suggestions`: group, member, and the person they dismissed.
- `spouse_proposals`: proposer, partner asked, status (`pending`, `accepted`, `declined`,
  `cancelled`), when it was made and answered.
- Group links are rows of the friends component's `invitations`, of kind `group`, with the group's
  id.
- `deeds.couple_deed`: whether the deed is a couple's deed, set on confirmation.

All are created by a new Flyway migration; earlier migrations are not changed. Leaderboards and
suggestions are worked out when asked for, not stored.

## API

All under `/api`, signed in, with the platform's error shape. Users appear as in `/api/me`. A group
that does not exist and one the person is not in both give `404 no_such_group`. A spouse group's
`name` and `owner` are null.

| Request | Does |
|---|---|
| `GET /api/groups` | The person's groups (`id`, `type`, `name`, `owner`, `memberCount`, and `partner` for a spouse group), their pending group invitations, and their pending spouse proposals in and out. |
| `POST /api/groups` `{"name"}` | Creates a friends group. `201`. |
| `GET /api/groups/{id}` | The group, its members (with when they joined) and whether the person is the owner. |
| `PATCH /api/groups/{id}` `{"name"}` | Renames (owner only). |
| `GET /api/groups/{id}/leaderboard?from=YYYY-MM-DD` | The leaderboard; without `from`, all time. Each row: `rank`, `member`, `points`, `deeds`. |
| `DELETE /api/groups/{id}/members/{userId}` | Leaves (one's own ID) or removes a member (owner only). `204`. |
| `POST /api/groups/{id}/invitations` `{"userId"}` | Invites a friend. `201`. |
| `POST /api/group-invitations/{id}/accept` and `/decline` | Answers an invitation. |
| `GET /api/groups/{id}/suggestions` | The person's suggestions for the group, each with `memberFriends`. |
| `POST /api/groups/{id}/suggestions/{userId}/dismiss` | Dismisses one. `204`. |
| `GET /api/groups/{id}/invite-link` and `POST .../invite-link/reset` | The group link, made if missing, and resetting it (owner only). |
| `POST /api/spouse-proposals` `{"friendId"}` | Proposes. `201`. |
| `POST /api/spouse-proposals/{id}/accept` and `/decline`; `DELETE /api/spouse-proposals/{id}` | Answers or cancels a proposal. |
| `GET /api/spouse` | `{"groupId", "partner"}`, or `{"groupId": null, "partner": null}`. |

The group link is opened and accepted through the friends component's `GET /api/invitations/{token}`
and `POST /api/invitations/{token}/accept`, which report the kind `group` and the group's name.

Errors: `400 invalid_group` (name), `400 invalid_range` (`from`), `403 not_owner`, `404 not_friends` (inviting or proposing to
someone who is not a friend), `404 no_such_member`, `409 already_member`, `409 not_invitable`
(declined before), `409 spouse_group` (asking a spouse group for what only friends groups have), `409 group_full` (50 members), `409 too_many_groups` (20 friends groups),
`409 in_spouse_group` (either person is already in one), `409 proposal_pending` (one outgoing
proposal already), `404 no_such_invitation` and `404 no_such_proposal`.

## Pages

This component owns two views of the web client, reached by a **Groups** link on the home view:

- **Groups** (`/groups`): the person's groups, pending group invitations with **Accept** and
  **Decline**, spouse proposals with **Accept**, **Decline** or **Cancel**, **New group** (a name),
  and **Propose a spouse group** (choosing a friend) for someone not in one.
- **Group** (`/groups/<id>`): for a friends group, the name, the date range picker and leaderboard,
  members, **Invite a friend**, the person's suggestions with **Invite** and **Dismiss**, **Leave**,
  and for the owner **Rename**, **Remove** beside members, and the group link with **Share**, **Copy
  link** and **Reset**. For a spouse group, the two partners, the balance, the spouse guide and
  **Leave**.

Wording:

| Moment | Text |
|---|---|
| Invitation | *Name* invited you to join *Group name*. |
| Spouse proposal | *Name* wants to start a spouse group with you. |
| Confirm leaving a friends group | Leave *Group name*? |
| Confirm leaving a spouse group | Leave your spouse group with *Name*? It ends for both of you. |
| Confirm removing a member | Remove *Name* from *Group name*? |
| Confirm resetting the link | Make a new link? The current link will stop working. |
| Already a member (link) | You're already in *Group name*. |
| Group full | *Group name* is full. |

## Dependencies on other components

- **Friends.** Group links are a new kind of invitation in the friends component's `invitations`,
  opened on its invitation page, which shows the group variants above; joining by link also makes the
  visitor the owner's friend. Group-mates become a friend-suggestion source. Friends tells groups when
  a friendship ends, in the same transaction, so a spouse group between the two ends.
- **Deeds.** Confirming a deed asks groups whether its two people share a spouse group and records the
  answer as `couple_deed`. The deeds view asks `GET /api/spouse` to choose the points guide.
  Leaderboards read confirmed deeds and the balance comes from the deeds component.
- **Web client.** The **Groups** link on the home view and the two views.
- **Dashboard.** Reads groups, leaderboards and the spouse partner for its group and spouse
  sections.

## Decisions & Alternatives

| Decision | Chosen | Alternatives Considered | Rationale |
|---|---|---|---|
| Owner leaving | The earliest-joined member becomes owner; the last to leave deletes the group | The owner chooses a successor first; the group closes | The group carries on without an extra step, and no one person can end a group others enjoy. |
| Group size | 50 members; 20 friends groups per person | No limits | Bounds leaderboards and the dashboard while leaving room for real friendship circles. |
| Suggestion threshold | Friends with at least two members, shown only to members who are their friends | One member; shown to every member | One shared friend is only a friend of a friend; only friends can invite, so others could not act on it. |
| Dismissed suggestions | Hidden for that member and group only | Hidden for the whole group | Matches friend suggestions; one member's choice should not decide for the others. |
| Declined invitations | Nobody can invite that person to that group until they next join it; the link still works | Anyone can invite again; blocked for good | Stops a group pestering someone, while the person can still change their mind; once they have joined, the old refusal no longer says anything. |
| Small groups | Leaderboards shown at any size, although in a group of three each member can work out the points between the other two | Hiding the leaderboard below four members | Members chose to compare totals with each other; a table that appears only later would make small groups pointless. |
| Joining by link | Also makes the visitor the owner's friend | Group membership only | A newcomer otherwise has nobody in the group to record deeds with, so would score nothing. |
| Group-mates as friend suggestions | Yes | No | Groups are where people meet friends of friends; deeds within a group need friendships. |
| Deeds before joining | Count on the leaderboard | Only deeds after both joined | A group compares what its members do for each other, not how long they have been in it; no join dates to reason about. |
| Spouse group name | None; the two names | A chosen name | Two names say it all, and there is nothing to agree on. |
| Couple's deed | Recorded on the deed when confirmed | Worked out from spouse-group history when counting | Never changes, so scores do not jump, and counting needs no history of past spouse groups. |
| Range lengths | 7, 30 and 365 days ending today | Calendar weeks, months and years | Rolling ranges always hold a full period; fixed day counts are simple to explain and test. |

## Open Questions & Future Decisions

### Deferred

1. **Notifications.** Telling people about invitations and proposals outside the app.
2. **Group achievements.** Achievements for a group as a whole, decided with the achievements
   design.

## References

- [High-level design](../../high-level-design.md)
- [Friends design](../friends/friends-design.md)
- [Deeds design](../deeds/deeds-design.md)

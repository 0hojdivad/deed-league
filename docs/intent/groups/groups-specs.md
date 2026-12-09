# Groups — EARS Specs

Design: [groups-design.md](groups-design.md)

"The application" means the DeedLeague Spring Boot application. "A person" is a signed-in user; a
user as the API shows it is `{"id", "displayName", "pictureUrl"}`. A group's **members** are its
current members. A **friends group** has an **owner**; a **spouse group** has exactly two members,
its **partners**. A **counted deed** of a group is a deed whose status is `confirmed` (an open removal
request does not change that), whose doer and recipient are both members of the group, and which is
not a couple's deed. Every `/api` request here requires sign-in and uses the platform's error shape.
"In name order" means ordered by display name ignoring letter case, then by user ID.

## Friends groups

- [x] **GRP-MAKE-001**: When a person requests `POST /api/groups` with a valid `name`, the application shall create a friends group with that name, make the person its owner and only member, and respond `201` with the group.
- [x] **GRP-MAKE-002**: The application shall store a group's name with leading and trailing whitespace trimmed, and accept it only when the trimmed name is 1 to 40 Unicode characters (code points) and contains no line break or other control character; otherwise it shall respond `400` with error `invalid_group` and change nothing.
- [x] **GRP-MAKE-003**: If a person who is already a member of 20 friends groups creates or joins another, by any means and including when joins happen at the same moment, then the application shall respond `409` with error `too_many_groups` and change nothing.
- [x] **GRP-MAKE-004**: When the owner of a friends group requests `PATCH /api/groups/{id}` with a valid `name`, the application shall rename the group and respond `200` with it.
- [x] **GRP-MAKE-005**: If a member of a friends group who is not its owner requests a rename, a member's removal, or the group link or its reset, then the application shall respond `403` with error `not_owner` and change nothing.
- [x] **GRP-MAKE-006**: If a person names a group that does not exist or that they are not a member of, then the application shall respond `404` with error `no_such_group`, without saying whether the group exists.
- [x] **GRP-MAKE-007**: When a person requests `GET /api/groups`, the application shall respond `200` with `groups` (their groups, spouse group first, then friends groups by name ignoring letter case, each with `id`, `type`, `name`, `owner`, `memberCount`, and `partner` for a spouse group, whose `name` and `owner` are null), `invitations` (their pending group invitations, each with `id`, the group's `id` and `name`, and `from`), and `proposals` (`incoming` and `outgoing` pending spouse proposals, each with `id` and the other person).
- [x] **GRP-MAKE-008**: When a member requests `GET /api/groups/{id}`, the application shall respond `200` with the group's `id`, `type`, `name`, `owner`, `members` (users in name order, each with `joinedAt`) and `iAmOwner`; for a spouse group `name` and `owner` are null and `iAmOwner` is false.
- [x] **GRP-MAKE-009**: The application shall never let a friends group have more than 50 members, including when people join at the same moment; a join that would exceed it shall be refused with `409` and error `group_full`.
- [x] **GRP-MAKE-010**: When a join breaks both limits, the application shall refuse it with `too_many_groups` rather than `group_full`.

## Leaving and removing

- [x] **GRP-MEM-001**: When a member of a friends group requests `DELETE /api/groups/{id}/members/{userId}` with their own ID, the application shall remove them from the group and respond `204`.
- [x] **GRP-MEM-002**: When the owner of a friends group requests `DELETE /api/groups/{id}/members/{userId}` for another member, the application shall remove that member, record that they were removed from the group, and respond `204`.
- [x] **GRP-MEM-003**: If `DELETE /api/groups/{id}/members/{userId}` names someone who is not a member of the group, then the application shall respond `404` with error `no_such_member` and change nothing.
- [x] **GRP-MEM-004**: When the owner leaves a friends group that has other members, the application shall make the member who joined earliest (the lowest user ID among equals) the owner.
- [x] **GRP-MEM-005**: When the last member leaves a friends group, the application shall delete the group with its invitations, link, removals and dismissed suggestions.
- [x] **GRP-MEM-006**: When a person removed from a group joins it again by invitation, the application shall forget that they were removed.

## Invitations

- [x] **GRP-INV-001**: When a member of a friends group requests `POST /api/groups/{id}/invitations` with the `userId` of one of their friends who can be invited, the application shall create a pending invitation from the member to that friend and respond `201` with it.
- [x] **GRP-INV-002**: If the invited person is not the member's friend, then the application shall respond `404` with error `not_friends`; if they are already a member, `409` with error `already_member`; if they declined an invitation to this group and have not joined it since, `409` with error `not_invitable`; and in each case change nothing.
- [x] **GRP-INV-003**: When a person is invited to a group while they already have a pending invitation to it, the application shall create no other invitation and respond `200` with the pending one.
- [x] **GRP-INV-004**: When the invited person requests `POST /api/group-invitations/{id}/accept` for a pending invitation, the application shall add them to the group, mark the invitation accepted, and respond `200` with the group.
- [x] **GRP-INV-005**: When the invited person requests `POST /api/group-invitations/{id}/decline` for a pending invitation, the application shall mark it declined and respond `204`, without telling the inviter.
- [x] **GRP-INV-006**: If a person answers an invitation that is not pending or not to them, then the application shall respond `404` with error `no_such_invitation` and change nothing.
- [x] **GRP-INV-007**: When a person joins a group by any means, the application shall mark their other pending invitations to that group cancelled.
- [x] **GRP-INV-009**: The application shall keep a pending invitation open when its inviter leaves the group or stops being the invited person's friend.
- [x] **GRP-INV-008**: If an accepted invitation is refused because the group is full or the person is in 20 friends groups, then the application shall leave the invitation pending.

## The group link

- [x] **GRP-LINK-001**: When the owner of a friends group requests `GET /api/groups/{id}/invite-link`, the application shall respond `200` with the group's link, `https://<host>/join/<token>`, made as the friends component makes tokens, making one if the group has none.
- [x] **GRP-LINK-002**: When the owner requests `POST /api/groups/{id}/invite-link/reset`, the application shall stop the group's current link working and respond `200` with a new one.
- [x] **GRP-LINK-003**: The application shall show a group link's inviter as the group's current owner, including after ownership passes to another member.
- [x] **GRP-LINK-004**: When anyone requests `GET /api/invitations/{token}` for a working group link, the application shall respond `200` with the inviter, the kind `group`, and the group's `id` and `name`.
- [x] **GRP-LINK-005**: When a person who is not a member requests `POST /api/invitations/{token}/accept` for a working group link, the application shall add them to the group and respond `200` with the inviter and the group.
- [x] **GRP-LINK-006**: When a person joins a group by its link, the application shall make them and the group's current owner friends if they are not already, unless that owner removed them as a friend.
- [x] **GRP-LINK-007**: If a member requests `POST /api/invitations/{token}/accept` for their group's link, then the application shall respond `409` with error `already_member` and change nothing.
- [x] **GRP-LINK-008**: If a person removed from a group tries to open or accept its link, then the application shall respond `410` with error `invitation_gone`, as for a link that does not work.
- [x] **GRP-LINK-009**: When a group is deleted, the application shall stop its link working.
- [x] **GRP-LINK-010**: The application shall word a group link's preview title "*Name* invites you to join *Group*" and its message "Join *Group* on *App* and see who does the most for each other.", with the owner's display name, the group's name and the brand name, and HTML-escape the names wherever it inserts them into served HTML.
- [x] **GRP-LINK-011**: When a visitor who is not signed in opens a working group link, the page shall show the owner's display name and picture, the group's name and **Sign in with Facebook to join**, returning to the same page after sign-in.
- [x] **GRP-LINK-012**: When a signed-in person who is not a member opens a working group link, the page shall show the owner, the group's name, **Join** and **No thanks**; after **Join** succeeds it shall take them to the group's view, and **No thanks** shall take them to `/` and change nothing.
- [x] **GRP-LINK-013**: When a member opens their group's link, the page shall say "You're already in *Group*." with a link to the group's view.
- [x] **GRP-LINK-014**: When **Join** is refused because the group is full, the page shall say "*Group* is full."
- [x] **GRP-LINK-015**: When **Join** is refused because the person is in 20 friends groups, the page shall say "You're in 20 groups already. Leave one to join *Group*."

## Suggestions

- [x] **GRP-SUGG-001**: When a member of a friends group requests `GET /api/groups/{id}/suggestions`, the application shall respond `200` with at most 20 users, each with `memberFriends`: people who are not members, are friends with at least two members, and are the asking member's friends.
- [x] **GRP-SUGG-002**: The application shall never suggest for a group someone with a pending invitation to it, someone who declined an invitation to it and has not joined it since, someone removed from it, or someone the asking member dismissed for it.
- [x] **GRP-SUGG-003**: The application shall order group suggestions by `memberFriends` from most to fewest, then in name order.
- [x] **GRP-SUGG-004**: When a member requests `POST /api/groups/{id}/suggestions/{userId}/dismiss`, the application shall stop suggesting that user to that member for that group only, and respond `204`.

## Spouse groups

- [x] **GRP-SPOUSE-001**: When a person requests `POST /api/spouse-proposals` with the `friendId` of one of their friends, while neither is in a spouse group and the person has no pending outgoing proposal, the application shall create a pending proposal and respond `201` with it.
- [x] **GRP-SPOUSE-002**: If a proposal names someone who is not the person's friend, then the application shall respond `404` with error `not_friends`; if either person is in a spouse group, `409` with error `in_spouse_group`; if the person already has a pending outgoing proposal, `409` with error `proposal_pending`; and in each case change nothing.
- [x] **GRP-SPOUSE-003**: When a person proposes to someone who has a pending proposal to them, the application shall accept that proposal instead, as in GRP-SPOUSE-004 (cancelling the person's own outgoing proposal, if any), and respond `200` with the group, even if the person has a pending outgoing proposal.
- [x] **GRP-SPOUSE-004**: When the person asked requests `POST /api/spouse-proposals/{id}/accept` for a pending proposal, while neither is in a spouse group, the application shall create a spouse group with the two as partners, mark the proposal accepted, cancel every other pending proposal to or from either of them, and respond `200` with the group.
- [x] **GRP-SPOUSE-005**: If a proposal is accepted while either person is in a spouse group, then the application shall respond `409` with error `in_spouse_group` and cancel the proposal.
- [x] **GRP-SPOUSE-006**: When the person asked declines a pending proposal, or the proposer requests `DELETE /api/spouse-proposals/{id}`, the application shall mark it declined or cancelled and respond `204`; if the proposal is not pending or not theirs to answer or cancel, it shall respond `404` with error `no_such_proposal`.
- [x] **GRP-SPOUSE-007**: The application shall never let a person be in more than one spouse group, including when proposals are accepted at the same moment.
- [x] **GRP-SPOUSE-008**: When a partner requests `DELETE /api/groups/{id}/members/{userId}` with their own ID for their spouse group, the application shall end the spouse group for both and respond `204`; for the other partner's ID it shall respond `403` with error `not_owner`.
- [x] **GRP-SPOUSE-009**: When the friendship between two partners ends, the application shall end their spouse group in the same transaction.
- [x] **GRP-SPOUSE-012**: When the friendship between two people ends, the application shall cancel any pending spouse proposal between them in the same transaction.
- [x] **GRP-SPOUSE-013**: If a proposal is accepted while its two people are not friends, then the application shall respond `404` with error `not_friends` and cancel the proposal.
- [x] **GRP-SPOUSE-010**: If a person asks for invitations, a link, suggestions or a leaderboard of a spouse group, or to rename it, then the application shall respond `409` with error `spouse_group` and change nothing.
- [x] **GRP-SPOUSE-011**: When a person requests `GET /api/spouse`, the application shall respond `200` with `groupId` and `partner` (a user) for their spouse group, or both null when they have none.

## Leaderboards

- [x] **GRP-BOARD-001**: When a member of a friends group requests `GET /api/groups/{id}/leaderboard`, the application shall respond `200` with one row for each member: `rank`, `member` (a user), `points` (the total points of the group's counted deeds the member did) and `deeds` (the number of them).
- [x] **GRP-BOARD-002**: When the request gives `from` as a real calendar date written `YYYY-MM-DD`, the application shall count only deeds that happened on or after that day.
- [x] **GRP-BOARD-003**: If `from` is given but is not a real calendar date written `YYYY-MM-DD`, then the application shall respond `400` with error `invalid_range`.
- [x] **GRP-BOARD-004**: The application shall order leaderboard rows by points from most to fewest, then in name order, and give members with equal points the same rank, the next rank skipping as many places as shared it (1, 2, 2, 4).
- [x] **GRP-BOARD-005**: The application shall count a group's deeds whenever they happened, before or after their two people joined it.
- [x] **GRP-BOARD-006**: The application shall never include in any groups answer a deed's description, its other person, or any deed other than as part of a total.

## A couple's deeds

- [x] **GRP-COUPLE-001**: When the deeds component asks whether two people share a spouse group, the application shall answer yes only while they are the two partners of one.
- [x] **GRP-COUPLE-002**: The application shall never count a couple's deed on a friends group's leaderboard, including after the spouse group it was confirmed in has ended.

## Pages

- [x] **GRP-UI-001**: The groups view at `/groups` shall show the person's groups, each linking to its view at `/groups/<id>`; their pending invitations with **Accept** and **Decline**; incoming spouse proposals with **Accept** and **Decline** and an outgoing one with **Cancel**; **New group** with a name field; and, while the person is in no spouse group and has no outgoing proposal, **Propose a spouse group** with a choice of their friends.
- [x] **GRP-UI-002**: The groups view shall word an invitation "*Name* invited you to join *Group*." and an incoming proposal "*Name* wants to start a spouse group with you."
- [x] **GRP-UI-003**: The view of a friends group shall show its name; a date range picker with **All time** (chosen at first), **Last year**, **Last month** and **Last week**; the leaderboard with each row's rank, picture, display name, points and deeds; the members; **Invite a friend** with a choice of the person's friends who are not members; the person's suggestions with **Invite** and **Dismiss**; and **Leave**.
- [x] **GRP-UI-011**: When an invitation is refused with `not_invitable`, the group's view shall say "*Name* can't be invited to this group."
- [x] **GRP-UI-004**: When a range other than **All time** is chosen, the page shall ask for the leaderboard with `from` set to the day 364, 29 or 6 days before today in the browser's time zone, for the last year, month or week.
- [x] **GRP-UI-005**: While the person is a friends group's owner, its view shall also show **Rename**, **Remove** beside each other member, and the group link with **Share**, **Copy link** and **Reset**.
- [x] **GRP-UI-006**: The view of a spouse group shall show the two partners, the balance between them worded as in the friends view, the spouse guide, and **Leave**.
- [x] **GRP-UI-007**: The page shall ask for confirmation before leaving a group ("Leave *Group*?", or for a spouse group "Leave your spouse group with *Name*? It ends for both of you."), removing a member ("Remove *Name* from *Group*?"), and resetting the link ("Make a new link? The current link will stop working.").
- [x] **GRP-UI-008**: The groups views shall insert every display name and group name as text, never as HTML.
- [x] **GRP-UI-009**: When a person who is not signed in opens `/groups` or `/groups/<id>`, the page shall show the signed-out state with **Sign in with Facebook**.
- [x] **GRP-UI-010**: When the group in a `/groups/<id>` address does not exist or the person is not a member, the page shall say that the group could not be found, with a link to `/groups`.

## Data

- [x] **GRP-DATA-001**: The application shall create the groups tables and the `deeds.couple_deed` column in a new Flyway migration, leaving earlier migrations unchanged, with `couple_deed` false for every existing deed.

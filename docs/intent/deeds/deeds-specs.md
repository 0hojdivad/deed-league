# Deeds — EARS Specs

Design: [deeds-design.md](deeds-design.md)

"The application" means the DeedLeague Spring Boot application. "A person" is a signed-in user. A
deed's two people are its **creator** and its **other person**; for a deed with someone not yet on
DeedLeague, the other person is the **invitee** until they accept the deed invitation. A pending deed
**waits on** exactly one of its two people. "A deed as the API shows it" is the object described in
the design's *API* section, from the asking person's side. Every `/api` request here requires
sign-in and uses the platform's error shape.

## Recording a deed

- [x] **DEED-REC-001**: When a person requests `POST /api/deeds` with a valid `friendId` of one of their friends, `iDidIt`, `description`, `points` and `happenedOn`, the application shall record a pending deed with them as creator and that friend as other person, waiting on the friend, with 0 changes, and respond `201` with the deed.
- [x] **DEED-REC-002**: The application shall make the creator the deed's doer when `iDidIt` is true, and its recipient otherwise.
- [x] **DEED-REC-003**: The application shall store a deed's description with leading and trailing whitespace trimmed, and accept it only when the trimmed description is 1 to 140 Unicode characters (code points) and contains no line break or other control character.
- [x] **DEED-REC-004**: The application shall accept points only as a JSON integer from 1 to 100, refusing strings, numbers with a fractional part or decimal point (such as `30.0`), and `null`.
- [x] **DEED-REC-005**: The application shall accept a `happenedOn` only as a real calendar date written `YYYY-MM-DD`, from 31 days before the server's current UTC date up to 1 day after it.
- [x] **DEED-REC-006**: If a deed's description, points, day or invitee name is missing or not accepted, then the application shall respond `400` with error `invalid_deed` and a `field` naming the first such field in the order `with`, `description`, `points`, `happenedOn`, `inviteeName`, and record nothing.
- [x] **DEED-REC-007**: If `friendId` is not the ID of one of the person's friends, then the application shall respond `404` with error `not_friends` and record nothing.
- [x] **DEED-REC-009**: If a person records a deed while 20 pending deeds they created already wait on the same other person or invitee name, then the application shall respond `429` with error `too_many_pending` and record nothing.
- [x] **DEED-REC-008**: If a request to `POST /api/deeds` gives both or neither of `friendId` and `inviteeName`, then the application shall respond `400` with error `invalid_deed` and field `with`.

## Agreeing on a deed

- [x] **DEED-FLOW-001**: When the person a pending deed waits on requests `POST /api/deeds/{id}/confirm`, the application shall make the deed confirmed and respond `200` with it.
- [x] **DEED-FLOW-002**: When the person a pending deed waits on requests `POST /api/deeds/{id}/decline`, the application shall make the deed declined and respond `200` with it.
- [x] **DEED-FLOW-003**: When the person a pending deed waits on requests `POST /api/deeds/{id}/points` with points from 1 to 100 different from the deed's current points, while the deed has fewer than 3 changes, the application shall set the points, add 1 to its changes, make it wait on the other of its two people, and respond `200` with it.
- [x] **DEED-FLOW-004**: If a points change is requested for a deed that already has 3 changes, or with the deed's current points, then the application shall respond `409` with error `deed_changed` and change nothing.
- [x] **DEED-FLOW-005**: When the creator of a pending deed that waits on its other person (or invitee) requests `POST /api/deeds/{id}/withdraw`, the application shall make the deed withdrawn and respond `200` with it.
- [x] **DEED-FLOW-006**: If a person requests confirm, decline, a points change or withdraw for a deed that is not in a state allowing that action by that person, then the application shall respond `409` with error `deed_changed` and change nothing.
- [x] **DEED-FLOW-007**: When two actions on the same deed (confirm, decline, a points change, withdraw, or asking for, agreeing to, refusing or cancelling a removal) arrive at the same moment, the application shall apply at most one of them, and refuse the other with `409` and error `deed_changed`.
- [x] **DEED-FLOW-008**: If a person names a deed that does not exist or is not one of their own deeds, then the application shall respond `404` with error `no_such_deed`, without saying whether the deed exists.
- [x] **DEED-FLOW-009**: The application shall never change a deed that is declined, withdrawn or removed.
- [x] **DEED-FLOW-010**: When a deed is confirmed, the application shall record it as a couple's deed if, at that moment, its two people share a spouse group, and never change that afterwards.

## Removing a confirmed deed

- [x] **DEED-RM-001**: When one of a confirmed deed's two people requests `POST /api/deeds/{id}/removal` while no removal request is open and the two are friends, the application shall record that they asked for its removal and respond `200` with the deed.
- [x] **DEED-RM-002**: When the other of the two people requests `POST /api/deeds/{id}/removal/agree` while a removal request by the first is open, the application shall make the deed removed and respond `200` with it.
- [x] **DEED-RM-003**: When the other of the two people requests `POST /api/deeds/{id}/removal/refuse` while a removal request by the first is open, the application shall close the request, leave the deed confirmed, and respond `200` with it.
- [x] **DEED-RM-004**: When the person who asked for a removal requests `DELETE /api/deeds/{id}/removal` while their request is open, the application shall close the request and respond `200` with the deed.
- [x] **DEED-RM-005**: If a removal is asked for, agreed, refused or cancelled when the deed's state does not allow that action by that person (including asking while a request is open, answering one's own request, or asking while the two are not friends), then the application shall respond `409` with error `deed_changed` and change nothing.
- [x] **DEED-RM-006**: While a removal request is open, the application shall keep counting the deed as confirmed.

## Deeds with someone not yet on DeedLeague

- [x] **DEED-INV-001**: When a person requests `POST /api/deeds` with an `inviteeName` of 1 to 60 Unicode characters after trimming, with no line break or other control character, the application shall record a pending deed with no other person, waiting on the invitee, make a deed invitation for it, and respond `201` with the deed including its `inviteLink`.
- [x] **DEED-INV-002**: While a deed waits on an invitee who has not joined, the application shall show its creator the invitee's name as `inviteeName`, and the deed's invitation link as `inviteLink` only while that invitation works (null otherwise).
- [x] **DEED-INV-003**: When the deed invitation for a deed is accepted, the application shall make the accepting person the deed's other person, keep the deed pending and waiting on them, and stop showing `inviteeName` and `inviteLink`.
- [x] **DEED-INV-004**: When a deed waiting on an invitee is withdrawn, the application shall cancel its deed invitation.
- [x] **DEED-INV-005**: When a deed's invitation has expired unanswered, the application shall make the deed withdrawn within one minute.
- [x] **DEED-INV-007**: When the deed's invitee accepts its invitation at the same moment as its creator withdraws the deed, the application shall apply the two one after the other, never interleaved: if the withdrawal comes first, the acceptance shall get `410` with error `invitation_gone`; if the acceptance comes first, the two shall become friends with the deed handed over, and the withdrawal shall then apply to it.
- [x] **DEED-INV-006**: The application shall give the friends component a deed's summary (whether the creator did it, its points and its description) only while the deed is pending and waits on its invitee.

## When a friendship ends

- [x] **DEED-FRND-001**: When two people stop being friends, the application shall make every pending deed between them withdrawn.
- [x] **DEED-FRND-002**: When two people stop being friends, the application shall leave the confirmed deeds between them confirmed, and close any open removal request on them.
- [x] **DEED-FRND-003**: While two people are not friends, the application shall leave their balance out of `GET /api/balances`.

## Listing deeds

- [x] **DEED-LIST-001**: When a person requests `GET /api/deeds`, the application shall respond `200` with `waitingOnMe` (pending deeds waiting on them, and confirmed deeds with an open removal request by the other person), `waitingOnThem` (pending deeds waiting on the other person or an invitee, and confirmed deeds with an open removal request by them), and `history` (every other deed of theirs, most recently changed first, at most 100).
- [x] **DEED-LIST-002**: The application shall show each deed only to its two people.
- [x] **DEED-LIST-003**: The application shall show a deed's `inviteeName` and `inviteLink` only to its creator.

## Balances

- [x] **DEED-BAL-001**: When a person requests `GET /api/balances`, the application shall respond `200` with one entry for each of their friends: the friend as a user, `mine` (the total points of confirmed deeds the person did for that friend) and `theirs` (the total points of confirmed deeds that friend did for the person), over all time, counting deeds with an open removal request and never removed deeds.
- [x] **DEED-BAL-002**: The friends view shall show beside each friend "You're *N* ahead" when `mine` exceeds `theirs` by *N*, "*Name* is *N* ahead" when `theirs` exceeds `mine` by *N*, and "All square" when they are equal.

## Points guide

- [x] **DEED-GUIDE-001**: While a person is recording a deed, or changing a deed's points, with someone who is not their spouse-group partner, the page shall show beside the points the friends guide's examples: 1 Buying a coffee; 5 Lending a phone charger for the day; 10 Picking up shopping; 20 Cooking dinner; 30 A lift to the airport; 50 Helping move house; 75 Looking after the pets for a week; 100 Being there for someone through a really tough time.

- [x] **DEED-GUIDE-002**: While a person is recording a deed, or changing a deed's points, with their spouse-group partner (as `GET /api/spouse` gives when the deeds view opens), the page shall show beside the points, instead of the friends guide, the spouse guide's examples: 1 Making a cup of tea; 5 Taking the bins out without being asked; 10 Doing the washing-up when it was their turn; 20 Cooking a special dinner; 30 Breakfast in bed; 50 Assembling the flat-pack wardrobe; 75 Planning a surprise date night; 100 Letting them go on a weekend away with friends.
- [x] **DEED-GUIDE-003**: When the person changes who a deed being recorded is with, the page shall switch to the guide that fits the newly chosen person.

## Deeds view

- [x] **DEED-UI-001**: The deeds view at `/deeds` shall offer **Record a deed** with: who it was with (each friend, or "Someone not on DeedLeague yet" with a name field), who did it ("I did it" or "They did it"), what was done, the points, and the day it happened, defaulting to today in the browser's time zone.
- [x] **DEED-UI-002**: When a deed with someone not yet on DeedLeague has been recorded, the deeds view shall show its invitation link with **Share** and **Copy link**.
- [x] **DEED-UI-003**: The deeds view shall list deeds waiting on the person with **Confirm**, **Decline** and **Change points** (the last only while the deed has fewer than 3 changes), and removal requests waiting on them with **Agree** and **Refuse**.
- [x] **DEED-UI-004**: The deeds view shall list deeds waiting on the other person, with **Withdraw** on deeds the person created, and the invitation link with **Share** and **Copy link** on deeds waiting on an invitee.
- [x] **DEED-UI-005**: The deeds view shall list the history, with **Ask to remove** on confirmed deeds with no open request, and **Cancel request** on those whose removal the person asked for.
- [x] **DEED-UI-006**: The deeds view shall show for each deed the other person's display name (or the invitee's name), who did it, the description, the points, the day it happened, and its status, inserting names and descriptions as text, never as HTML.
- [x] **DEED-UI-007**: When a deed action is refused with `deed_changed`, the deeds view shall say "That deed has changed. Here it is as it is now." and show the deeds as they now are.
- [x] **DEED-UI-008**: When a person who is not signed in opens `/deeds`, the page shall show the signed-out state.

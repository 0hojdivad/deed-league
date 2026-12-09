# Friends — EARS Specs

Design: [friends-design.md](friends-design.md)

"The application" means the DeedLeague Spring Boot application. "A person" is a signed-in DeedLeague
user. A user as returned by the API is the object `{"id", "displayName", "pictureUrl"}`. An
"invitation" is a personal link, a deed invitation or a group link (see the groups specs); a "working" invitation is one that has not been
reset, cancelled, used (deed invitations) or expired. Every `/api` request here requires sign-in,
except `GET /api/invitations/{token}`; errors use the platform's `{"error": "<code>"}` shape.

## Friendships

- [x] **FRND-SHIP-001**: The application shall hold each friendship between two different users once, and treat it as symmetrical: each is the other's friend.
- [x] **FRND-SHIP-002**: When a person requests `GET /api/friends`, the application shall respond `200` with their friends as users, ordered by display name.
- [x] **FRND-SHIP-003**: When a person requests `DELETE /api/friends/{userId}` for a friend, the application shall end the friendship and respond `204`.
- [x] **FRND-SHIP-004**: If a person requests `DELETE /api/friends/{userId}` for someone who is not their friend, then the application shall respond `404` with error `not_friends`.
- [x] **FRND-SHIP-006**: When a friendship ends, the application shall tell the deeds component which two people stopped being friends, in the same transaction.
- [x] **FRND-SHIP-007**: When a friendship ends, the application shall tell the groups component which two people stopped being friends, in the same transaction.
- [x] **FRND-SHIP-005**: When a friendship has ended, the application shall allow the two people to become friends again by any of the usual ways.

## Personal links

- [x] **FRND-LINK-001**: When a person requests `GET /api/invite-link`, the application shall respond `200` with their personal link, `https://<host>/join/<token>`, making one if they have none.
- [x] **FRND-LINK-002**: The application shall make each invitation's token as the first 128 bits of HMAC-SHA256, keyed with `LINK_SECRET`, of the invitation's ID and its own 128-bit random salt, base64url-encoded without padding (22 characters).
- [x] **FRND-LINK-003**: The application shall store only the SHA-256 hash of each invitation token (for looking it up) and the invitation's salt, never the token itself or `LINK_SECRET`.
- [x] **FRND-LINK-006**: If `LINK_SECRET` is not set, or is shorter than 32 characters, then the application shall stop at start-up with a message naming `LINK_SECRET`.
- [x] **FRND-LINK-004**: The application shall allow a person's personal link to be accepted by any number of people while it works.
- [x] **FRND-LINK-005**: When a person requests `POST /api/invite-link/reset`, the application shall stop their current personal link working and respond `200` with a new one.

## Deed invitations

- [x] **FRND-DINV-001**: When the deeds component asks for an invitation for a deed, the application shall make a deed invitation carrying that deed, with the deed's creator as inviter, working until 30 days after it is made and not from that moment on.
- [x] **FRND-DINV-002**: When a deed invitation has been accepted, the application shall stop it working; if several people accept the same deed invitation at the same moment, exactly one acceptance shall succeed and the others shall get `410` with error `invitation_gone`.
- [x] **FRND-DINV-003**: When the deed a deed invitation carries is withdrawn, the application shall cancel the invitation.
- [x] **FRND-DINV-005**: When the deeds component asks for the link of a deed's working deed invitation, the application shall give the invitation's link, and nothing when the deed has no working invitation.
- [x] **FRND-DINV-006**: When a deed invitation expires unanswered, the application shall tell the deeds component, within one minute, which deed's invitation expired.
- [x] **FRND-DINV-004**: When a deed invitation is accepted, the application shall hand its deed to the deeds component with the accepting person as the deed's other person.

## Opening and accepting invitations

- [x] **FRND-INV-001**: When a browser requests `/join/<anything>`, the application shall respond `200` with the web client's page, whether or not the visitor is signed in, whether or not the invitation works, and whatever form the token has, apart from URL-encoded characters the platform rejects in every path (such as an encoded `/`).
- [x] **FRND-INV-002**: When anyone requests `GET /api/invitations/{token}` for a working invitation, the application shall respond `200` with the inviter (as a user), the kind (`personal`, `deed` or `group`), and for a deed invitation the deed's points and whether the inviter did or received the deed.
- [x] **FRND-INV-003**: When a signed-in person who is not the inviter requests `GET /api/invitations/{token}` for a working deed invitation, the application shall also include the deed's description.
- [x] **FRND-INV-004**: The application shall not include a deed's description in any answer to a visitor who is not signed in, nor in the HTML served for `/join/<token>`.
- [x] **FRND-INV-005**: If `GET /api/invitations/{token}` or `POST /api/invitations/{token}/accept` names a token that matches no working invitation, including a malformed token of any length or characters, then the application shall respond `410` with error `invitation_gone`, without saying whether the token ever existed.
- [x] **FRND-INV-006**: When a person who is not the inviter's friend requests `POST /api/invitations/{token}/accept` for a working invitation, the application shall make them and the inviter friends and respond `200` with the inviter as a user.
- [x] **FRND-INV-007**: If a person requests `POST /api/invitations/{token}/accept` for their own personal link or deed invitation, then the application shall respond `409` with error `own_invitation` and change nothing.
- [x] **FRND-INV-008**: If a person requests `POST /api/invitations/{token}/accept` for a working personal link of someone who is already their friend, then the application shall respond `409` with error `already_friends` and change nothing.
- [x] **FRND-INV-009**: When a person who is already the inviter's friend accepts a working deed invitation, the application shall hand the deed to the deeds component as for a new friend and respond `200`.
- [x] **FRND-INV-011**: If a person whom the owner of a personal link removed as a friend tries to accept that link, then the application shall respond `410` with error `invitation_gone`, as for a link that does not work.
- [x] **FRND-INV-010**: When accepting an invitation (including joining a group by its link) makes a person and the inviter friends while a friend request is pending between them, the application shall mark that request accepted.

## Invitation page

- [x] **FRND-PAGE-001**: When a visitor who is not signed in opens a working personal link or deed invitation, the page shall show the inviter's display name and picture, the invitation message, and a **Sign in with Facebook to accept** link.
- [x] **FRND-PAGE-002**: When a visitor signs in from an invitation page, the application shall return them to that `/join/<token>` page after sign-in.
- [x] **FRND-PAGE-003**: The application shall only return a person after sign-in to a path that is exactly `/join/` followed by 22 base64url characters (`A`–`Z`, `a`–`z`, `0`–`9`, `-`, `_`), and to `/` otherwise.
- [x] **FRND-PAGE-010**: If sign-in started from an invitation page fails or is cancelled, then the application shall return the person to that `/join/<token>` page with `signin=failed`, and the page shall show the message "Sign-in with Facebook didn't complete. Please try again." and then remove the query string from the address bar.
- [x] **FRND-PAGE-004**: When a signed-in person who is not the inviter's friend opens a working personal link or deed invitation, the page shall show the inviter, the invitation message (and for a deed invitation, the deed's description), and **Accept** and **No thanks** buttons.
- [x] **FRND-PAGE-005**: When **Accept** succeeds on a personal link or deed invitation, the page shall say that the person and the inviter are now friends.
- [x] **FRND-PAGE-006**: When **No thanks** is pressed on a personal link or deed invitation, the page shall leave the invitation unchanged and take the person to `/`.
- [x] **FRND-PAGE-007**: When the inviter opens their own personal link or deed invitation, the page shall say that this is their own link, with **Share** and **Copy link**.
- [x] **FRND-PAGE-008**: When a person opens a personal link of someone already their friend, the page shall say that they are already friends.
- [x] **FRND-PAGE-009**: When an invitation does not work, the page shall say that the link no longer works and suggest asking the inviter for a new one.

## Invitation messages

- [x] **FRND-MSG-001**: The application shall word a personal link's preview title "*Name* wants to keep score of good deeds with you" and its message "Join *Name* on *App*, where the favours friends do for each other earn points.", where *Name* is the inviter's display name and *App* the brand name.
- [x] **FRND-MSG-002**: The application shall word a deed invitation from the deed's doer with the preview title "*Name* did you a good deed worth *N* points" and the message "*Name* has logged a good deed for you on *App*. Join to confirm it, or haggle over the points, and start keeping score.", where *N* is the deed's points.
- [x] **FRND-MSG-003**: The application shall word a deed invitation from the deed's recipient with the preview title "*Name* wants to thank you with *N* points" and the message "*Name* has given you *N* points on *App* for a good deed you did. Join to claim them and start keeping score."
- [x] **FRND-MSG-004**: When the application serves `/join/<token>` for a working invitation, it shall include in the HTML Open Graph `og:title` and `og:description` set to the invitation's preview title and message, and `og:image` set to the brand logo as an absolute URL.
- [x] **FRND-MSG-005**: When the application serves `/join/<token>` for an invitation that does not work, it shall include no inviter's name, and for a group link no group name, in the HTML.
- [x] **FRND-MSG-006**: The application shall HTML-escape the inviter's display name wherever it inserts it into served HTML.
- [x] **FRND-MSG-007**: When **Share** is pressed and the browser supports the Web Share API, the page shall open the share sheet with the invitation's message and link; otherwise the page shall offer **Copy link**, which copies the link.

## Friend requests

- [x] **FRND-REQ-001**: When a person requests `POST /api/friend-requests` with the ID of someone currently suggested to them, the application shall create a pending request from them to that person and respond `201` with the request.
- [x] **FRND-REQ-002**: If a person requests `POST /api/friend-requests` with the ID of someone not currently suggested to them, then the application shall respond `404` with error `not_suggested` and create nothing.
- [x] **FRND-REQ-003**: When a person sends a friend request to someone who already has a pending request to them, the application shall accept that request instead, making the two friends, and respond `200` with the new friend; when two people send each other requests at the same moment, they shall end as friends with no pending request between them.
- [x] **FRND-REQ-004**: The application shall hold at most one pending friend request between any two people, in either direction, including when requests are sent at the same moment.
- [x] **FRND-REQ-005**: When a person requests `GET /api/friend-requests`, the application shall respond `200` with `{"incoming": [...], "outgoing": [...]}`: their pending requests, each with its ID, the other person as a user, and when it was sent.
- [x] **FRND-REQ-006**: When the recipient of a pending request requests `POST /api/friend-requests/{id}/accept`, the application shall make the two friends, mark the request accepted, and respond `200` with the new friend.
- [x] **FRND-REQ-007**: When the recipient of a pending request requests `POST /api/friend-requests/{id}/decline`, the application shall mark the request declined and respond `204`.
- [x] **FRND-REQ-008**: When the sender of a pending request requests `DELETE /api/friend-requests/{id}`, the application shall mark the request cancelled and respond `204`.
- [x] **FRND-REQ-009**: If a person answers, or cancels, a request that is not pending, or that they are not the recipient (to answer) or sender (to cancel) of, then the application shall respond `404` with error `no_such_request` and change nothing.
- [x] **FRND-REQ-010**: While a request a person sent has been declined, the application shall show it to its sender as neither pending nor declined: it no longer appears in their outgoing requests, and they are told nothing.

## Suggestions

- [x] **FRND-SUGG-001**: When a person requests `GET /api/suggestions`, the application shall respond `200` with at most the first 50 of their suggestions in suggestion order, each a user with `source` (`facebook`, `group` or `friends`) and `sharedFriends` (the number of friends the two have in common).
- [x] **FRND-SUGG-002**: The application shall suggest to a person everyone who is a friend of at least one of their friends, everyone in their Facebook friend matches, and everyone who shares a friends group with them.
- [x] **FRND-SUGG-003**: The application shall never suggest to a person themselves, an existing friend, someone with a pending request between them in either direction, someone they dismissed, someone they removed as a friend or who removed them, or someone with a declined request between them in either direction.
- [x] **FRND-SUGG-004**: The application shall give a suggestion the source `facebook` when the person is in the Facebook friend matches, otherwise `group` when they share a friends group, and `friends` otherwise.
- [x] **FRND-SUGG-005**: The application shall order suggestions with source `facebook` first, then `group`, then the rest, each by `sharedFriends` from most to fewest, then by display name.
- [x] **FRND-SUGG-006**: When a person requests `POST /api/suggestions/{userId}/dismiss`, the application shall stop suggesting that user to that person, without changing anyone else's suggestions, and respond `204`.

## Facebook friends

- [x] **FRND-FB-001**: When a signed-in person opens `/friends/facebook`, the application shall send them to Facebook's login dialog asking for `public_profile` and `user_friends`.
- [x] **FRND-FB-002**: When Facebook returns with the person's consent, the application shall read all pages of their Facebook friends (`/me/friends`), replace the person's Facebook friend matches with the DeedLeague users whose Facebook IDs are among them, and redirect to `/friends?facebook=found`.
- [x] **FRND-FB-003**: If the person declines the permission, or the Facebook flow or friend request fails, then the application shall redirect to `/friends?facebook=failed` and leave the existing matches unchanged.
- [x] **FRND-FB-004**: The application shall not store the Facebook access token used to read friends.
- [x] **FRND-FB-005**: The application shall leave the signed-in person unchanged by the Facebook friends flow, whatever Facebook account answers it.
- [x] **FRND-FB-007**: If the Facebook account that answers the Facebook friends flow is not the signed-in person's own Facebook account, then the application shall redirect to `/friends?facebook=failed` and store no matches.
- [x] **FRND-FB-006**: If a person opens `/friends/facebook` while not signed in, then the application shall redirect them to `/`.

## Friends page

- [x] **FRND-UI-001**: The friends page at `/friends` shall show the person's friends with a **Remove** button for each, their incoming requests with **Accept** and **Decline**, their outgoing requests with **Cancel**, their suggestions with **Add** and **Dismiss**, their personal link with **Share**, **Copy link** and **Reset link**, and a **Find my Facebook friends** link to `/friends/facebook`.
- [x] **FRND-UI-002**: When the friends page is opened with `facebook=found` or `facebook=failed`, it shall say that the Facebook friends were found or could not be found, then remove the query string from the address bar.
- [x] **FRND-UI-003**: When **Remove** is pressed, the page shall ask the person to confirm before removing the friend.
- [x] **FRND-UI-004**: When **Reset link** is pressed, the page shall ask the person to confirm, saying that the old link will stop working.
- [x] **FRND-UI-005**: The friends page shall insert every display name as text, never as HTML.
- [x] **FRND-UI-006**: When a person who is not signed in opens `/friends`, the page shall show the signed-out state with **Sign in with Facebook**.

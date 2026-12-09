---
parent: high-level-design
prefix: FRND
---

# Friends

## Context and Design Philosophy

Every deed in DeedLeague is between two friends, so this component decides who can deal with whom.
It covers friendships, the ways they start (invite links, invitations carrying a deed, and friend
requests from suggestions), suggestions themselves, and connecting a person's Facebook friend list as
a source of suggestions.

DeedLeague has no email addresses, does not read a full friend list from anywhere, and does not let
people search for each other. People arrive through **links** that friends share with them, and find
people already here through **suggestions**. Three principles follow from the high-level tenets:

- **Both people agree to every friendship.** Accepting an invite link or a friend request is that
  agreement; nobody becomes someone's friend without acting themselves.
- **Nobody can be found who has not been connected to.** A person appears to others only through a
  link they or a friend shared, or as a suggestion to their friends' friends and Facebook friends.
- **Facebook is optional.** Everything here works without the Facebook friend list; it only adds
  suggestions.

## Friendships

A friendship is between two different people and is symmetrical: if Ann is Sam's friend, Sam is
Ann's. It records when it started. Either friend can **remove** the friendship at any time, without
the other being asked or told; they then stop appearing in each other's friend lists. What removal
means for deeds and groups between the two is decided by those components' designs.

Two people can become friends again after a removal, by the usual ways except two: the removed
person cannot use the remover's personal link, and the two are not suggested to each other. So a
removal is not undone by the removed person alone; the remover can always invite them again.

The **friend list** shows a person's friends, each with their display name and profile picture,
ordered by display name.

## Invite links and invitations

An **invitation** is a link that lets someone become the inviter's friend. There are two kinds:

- **Personal link.** Every person has one, made the first time they ask for it. It can be used by
  any number of people, until its owner **resets** it, which makes the old link stop working and
  gives a new one.
- **Deed invitation.** Made when a person records a deed with someone who is not on DeedLeague yet
  (see the deeds design). It is for one person: once accepted it stops working, even if two people
  accept at the same moment. It is cancelled when the deed is withdrawn, and stops working exactly 30
  days after it was made. What happens to the deed when its invitation expires unanswered is decided
  by the deeds design.
- **Group link.** A friends group's reusable link, managed by the group's owner. It is made, reset
  and accepted as the groups design describes, using the same tokens and invitation page.

A link has the form `https://deedleague.com/join/<token>`. The token is derived, not stored: it is
the first 128 bits of an HMAC-SHA256, keyed with the server secret `LINK_SECRET`, of the invitation's
ID and a random 128-bit salt kept with the invitation, base64url-encoded (22 characters). The server
can therefore show a link to its owner again whenever they ask, while the database holds only the
salt and a SHA-256 hash of the token (to find the invitation when a link is opened); without
`LINK_SECRET`, a copy of the database cannot be turned into working links.

`LINK_SECRET` is a required setting of at least 32 characters; the application does not start
without it. Changing it changes every link, so every link shared before stops working.

### Opening a link

The link opens the invitation page, which works whether or not the visitor is signed in:

| The visitor | The page shows |
|---|---|
| is not signed in | Who invited them and the invitation message, and **Sign in with Facebook to accept**. After signing in they come back to the same page; if sign-in fails they come back to it with the sign-in failure message. |
| is signed in, and not yet the inviter's friend | Who invited them, the message, and **Accept** and **No thanks**. |
| is the inviter | That this is their own link, and how to share it. |
| is already the inviter's friend | For a personal link, that they are already friends. For a deed invitation, the deed with **Accept** and **No thanks**, as for anyone else. |
| opened a link that was reset, cancelled, expired or already used | That the link no longer works, with a suggestion to ask the inviter for a new one. |

A group link's page has its own variants, described in the groups design.

**Accept** makes the visitor and the inviter friends straight away; the visitor's acceptance and
the inviter's sharing of the link are the two agreements. For a deed invitation it also hands the
deed to the deeds component, which makes the visitor the deed's other person, with the deed pending
with them. **No thanks** leaves things as they were; a personal link stays usable, and a deed
invitation stays open until it expires or is cancelled. Accepting an invitation while a friend
request is pending between the two also settles that request as accepted.

### Sharing a link

The page that offers a link has a **Share** button, which uses the phone's share sheet where the
browser supports it, and **Copy link** otherwise. The shared text and the link preview are the
invitation message.

### Invitation messages

The app's name in these messages is the brand name. A person is referred to by their display name,
never by a pronoun.

| Invitation | Preview title | Message |
|---|---|---|
| Personal link | *Dave* wants to keep score of good deeds with you | Join *Dave* on DeedLeague, where the favours friends do for each other earn points. |
| Deed invitation; the inviter did the deed | *Dave* did you a good deed worth *30* points | *Dave* has logged a good deed for you on DeedLeague. Join to confirm it, or haggle over the points, and start keeping score. |
| Deed invitation; the inviter received the deed | *Dave* wants to thank you with *30* points | *Dave* has given you *30* points on DeedLeague for a good deed you did. Join to claim them and start keeping score. |

The deed's description is not in the preview or the shared text: link previews can be seen by
anyone a link is forwarded to, and the description stays private until the invited person has signed
in. After signing in, the invitation page shows the description too.

The preview (Open Graph title, description and image) is in the HTML the server sends for
`/join/<token>`, because messaging apps build previews without running scripts. The image is the
brand logo.

## Friend requests

A person can send a **friend request** to someone **suggested** to them (see *Suggestions*), and
only to them: requests cannot be sent to arbitrary people, so nobody can be pestered by someone who
is not connected to them.

A request is **pending** until the other person **accepts** it (they become friends) or **declines**
it, or the sender **cancels** it. A declined request is not shown to the sender as declined; it
simply stays unanswered from their point of view, and from then on neither is suggested to the other. There is at most one pending request between two people at a time; if each sends one
to the other, the second send accepts the first instead.

A person sees their incoming pending requests, with accept and decline, and their outgoing pending
requests, with cancel.

## Suggestions

Suggestions are people a person may know, who are not already their friend:

- **Friends of friends**: people who are friends with at least one of the person's friends, shown
  with how many friends they share.
- **Facebook friends**: people the person is friends with on Facebook who also use DeedLeague, found
  when the person connects their Facebook friend list.
- **Group-mates**: people who share a friends group with the person.

A suggestion is never the person themselves, an existing friend, someone they have a pending
request with (either way), someone they have **dismissed**, someone either of them removed as a
friend, or someone with a declined request between them (either way). A
dismissed suggestion stays hidden for good, for the person who dismissed it only. Suggestions are
ordered with Facebook friends first, then group-mates, then by the number of shared friends, then
by display name, and at most the first 50 are shown.

Appearing as a suggestion to friends of one's friends is part of using DeedLeague; it is how people
find each other without search.

## Connecting Facebook friends

**Find my Facebook friends** sends the person through Facebook's login dialog asking for the
`user_friends` permission. When they agree, the server reads their Facebook friends who use
DeedLeague (Facebook's `/me/friends`, which returns only friends who also granted the permission),
reads every page of that list, matches them to DeedLeague users by Facebook ID, and stores the matches as the person's Facebook
suggestions. The Facebook access token is used for that one request and not kept, as for sign-in.

The person can connect again at any time to refresh the matches; each connection replaces the
previous matches. If they decline the permission or Facebook fails, the page says the Facebook
friends could not be found and nothing else changes.

Until Meta's App Review approves `user_friends` for the app, this works only for people who are
developers or testers of the Meta app; for anyone else, Facebook does not offer the permission and
the page says the Facebook friends could not be found.

This is its own authorization-code flow, separate from sign-in, requesting `public_profile` and
`user_friends`, with its own callback, `/friends/facebook/callback` (which must be one of the Meta
app's valid redirect URIs). The callback reads the friends and never touches the session's signed-in
person, whichever Facebook account answers.
It is only for signed-in people; anyone else opening it is sent to `/`. If the Facebook account that
answers is not the signed-in person's own, the flow fails and stores nothing, so one person's
suggestions never come from another person's Facebook account.

## Data

- `friendships`: one row per friendship, holding the two user IDs with the smaller ID first (so a
  pair appears once) and when it started.
- `friend_requests`: sender, recipient, status (`pending`, `accepted`, `declined`, `cancelled`),
  when it was sent and when it was answered. At most one pending request per pair, in either
  direction.
- `invitations`: the token hash and the salt the token is derived from, the inviter, the kind
  (`personal`, `deed` or `group`), the deed it carries (for a deed invitation), the group (for a
  group link), when it was made, when it expires (deed invitations), when it was used
  and by whom (deed invitations), and when it was reset or cancelled.
- `facebook_friend_matches`: a person and a matched DeedLeague user, and when the match was found.
- `dismissed_suggestions`: a person and someone they dismissed.
- `friend_removals`: who removed whom, kept until the two become friends again, so a removed person
  cannot use the remover's personal link and neither is suggested to the other.

Friends of friends are worked out from `friendships` when asked for, not stored.

## API

All under `/api`, signed in, using the platform's error shape. Users appear as
`{"id", "displayName", "pictureUrl"}`, as in `/api/me`.

| Request | Does |
|---|---|
| `GET /api/friends` | The friend list. |
| `DELETE /api/friends/{userId}` | Removes a friendship. `204`; `404 not_friends` if not friends. |
| `GET /api/friend-requests` | `{"incoming": [...], "outgoing": [...]}`, pending only. |
| `POST /api/friend-requests` `{"userId"}` | Sends a request to a suggested person. `201`; `404 not_suggested` if they are not a current suggestion. |
| `POST /api/friend-requests/{id}/accept` and `/decline` | Answers an incoming request. |
| `DELETE /api/friend-requests/{id}` | Cancels an outgoing request. |
| `GET /api/suggestions` | Suggestions, each with `source` (`facebook`, `group` or `friends`) and `sharedFriends`. |
| `POST /api/suggestions/{userId}/dismiss` | Dismisses a suggestion. `204`. |
| `GET /api/invite-link` | The person's personal link, made if they have none. |
| `POST /api/invite-link/reset` | Replaces it with a new link. |
| `GET /api/invitations/{token}` | What the invitation page shows (allowed when signed out, giving only the inviter and the kind and points). |
| `POST /api/invitations/{token}/accept` | Accepts. `200` with the new friend; `410 invitation_gone` if the link no longer works; `409 own_invitation` for the inviter's own link; `409 already_friends` for an existing friend's personal link. A token that does not work gets the same `410` whether or not it ever existed. |

Facebook friends are connected through `/friends/facebook`, which starts the OAuth2 flow, and its
callback, which redirects to the friends page with the outcome.

## Pages

This component owns two pages of the web client, in the web client's shell and style:

- **Friends** (`/friends`): the friend list with remove, incoming and outgoing requests, suggestions
  with add and dismiss, the personal link with share and reset, and **Find my Facebook friends**.
  Removing a friend and resetting the link each ask for confirmation first; the reset confirmation
  says the old link will stop working.
- **Invitation** (`/join/<token>`): as in *Opening a link*.

Wording on these pages:

| Moment | Text |
|---|---|
| Invitation accepted | You and *Name* are now friends. |
| Own invitation | This is your own invitation link. Share it with friends to keep score together. |
| Already friends | You and *Name* are already friends. |
| Link that does not work | This link no longer works. Ask the person who sent it for a new one. |
| Facebook friends found | Your Facebook friends on DeedLeague are now in your suggestions. |
| Facebook friends not found | Your Facebook friends couldn't be found. Please try again. |
| Confirm removing a friend | Remove *Name* from your friends? |
| Confirm resetting the link | Make a new link? Your current link will stop working. |

## Dependencies on other components

- **Accounts.** After signing in from an invitation page, the person must return to that page rather
  than `/`. The accounts sign-in flow keeps the invitation path for the redirect after sign-in, and after a
  failed sign-in. Only a path of exactly `/join/` and a 22-character token is kept, so it cannot
  become an open redirect.
- **Web client.** These are the client's first pages beyond `/`, so its History API routing is needed
  now: page paths outside `/api` serve the page, which shows the right view.
- **Groups.** Group links are invitations of kind `group`, opened on the invitation page; accepting
  one asks the groups component to add the visitor to the group, and makes the visitor the owner's
  friend as for a personal link. Groups supplies the group-mates source of suggestions. Friends tells
  groups when a friendship ends, in the same transaction, so a spouse group between the two ends.
- **Deeds.** Recording a deed with someone not yet on DeedLeague makes a deed invitation here;
  accepting it hands the deed to the deeds component, withdrawing the deed cancels it, and the deed's
  creator can be given its link again while it works. Friends tells deeds when a friendship ends (in
  the same transaction) and when a deed invitation expires unanswered (within a minute), so deeds can
  withdraw the pending deeds concerned. Friends
  reaches deeds through a small interface (a deed's summary for the invitation, and handing the deed
  over), so it can be built and tested before the deeds component exists.

## Decisions & Alternatives

| Decision | Chosen | Alternatives Considered | Rationale |
|---|---|---|---|
| How new people arrive | Personal invite links and deed invitations | Email invitations; search | There are no email addresses; links travel through the messaging apps people already use. |
| Accepting a link | Makes the two friends at once | A friend request the inviter must then accept | Sharing the link is the inviter's agreement; a second step would add nothing but delay. |
| Who can be sent a friend request | Only people currently suggested | Anyone, by user ID | Without search, a request to a stranger could only come from guessing IDs; limiting requests to suggestions keeps people unreachable by those with no connection to them. |
| Declined requests | Silent to the sender; afterwards neither is suggested to the other | Telling the sender; letting the sender ask again | Avoids awkwardness between people who know each other, and stops repeated requests. |
| After a removal | The removed person cannot use the remover's personal link, and neither is suggested to the other | Leaving links and suggestions as they were | A silent removal should not be undone by the removed person alone. |
| Removing a friend | Either friend, without notice | Requiring agreement; notifying | Nobody should be held in a friendship; notices about removal are hurtful and do not help. |
| Personal link | One reusable link per person, resettable | One-use links | A link shared in a group chat should work for everyone in it; reset stops a link that has spread too far. |
| Deed invitations | One use, cancelled with the deed, expire after 30 days | Never expiring | The deed is for one person; an old unanswered link should not stay usable forever. |
| Tokens | Derived with HMAC-SHA256 from a server secret and a per-invitation random salt; only a SHA-256 hash stored | Storing tokens; storing only a hash of a random token; sequential IDs | Owners must be able to see their links again, which a hash of a random token cannot give; storing tokens would let a leaked database be turned into working links. Deriving them needs one more secret setting, and changing that secret ends every link. |
| Deed description in previews | Left out until the invited person signs in | Shown in the preview | Previews travel further than intended; private by default. |
| Facebook friends | Optional, suggestions only, refreshed when the person connects again; token not kept | Asked at sign-in; kept in sync with a stored token | Most people never need it, App Review may never be granted, and storing Facebook tokens is something sign-in already avoids. |
| Suggestion order | Facebook friends, then shared friends, then name | Most recent activity | People one knows outside the app are the likeliest real friends. |

## Open Questions & Future Decisions

### Deferred

1. **Blocking.** Stopping a specific person from appearing as a suggestion or using one's links,
   beyond dismissing them.
2. **Notifications.** Telling people about incoming requests and accepted invitations outside the
   app (for example, web push); until then they see them when they open the app.
3. **Rate limits.** Limits on requests and link resets, if abuse appears.
4. **Meta App Review.** Applying for `user_friends`, with the screencast and privacy policy Meta asks
   for.

## References

- [Accounts design](../accounts/accounts-design.md): sign-in, the user record and `/api/me`.
- [Facebook Graph API: user friends](https://developers.facebook.com/docs/graph-api/reference/user/friends/)
- [The Open Graph protocol](https://ogp.me/)

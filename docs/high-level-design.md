# High-Level Design: DeedLeague

DeedLeague is a mobile-first social app for tracking good deeds and kindness between friends,
with friend balances, group leaderboards, a personal dashboard and achievements.

## Problem

Friends, partners and families do each other favours all the time, and most of it goes unnoticed or
is remembered unevenly: each side recalls what they did more clearly than what they received.
Keeping score informally ("you owe me one") is half the fun, but there is nowhere to keep that score
that both sides trust.

## Approach

DeedLeague keeps an agreed, light-hearted score of good deeds between friends.

### Friends

People sign in with Facebook and make friends inside DeedLeague. Deeds are only ever between two
friends. Friendships start in three ways:

- **Invite links.** Everyone has a personal link to share (by WhatsApp, Messenger or text). A person
  who opens it, signing up first if they are new, and accepts becomes the link owner's friend.
- **Deed invitations.** A deed can be recorded with someone not yet on DeedLeague; its link invites
  them to join, and accepting makes the two friends with the deed waiting for them.
- **Suggestions and requests.** The app suggests people you may know: friends of your friends and,
  if you choose to connect it, your Facebook friends who use DeedLeague. You send a friend request,
  and the other person accepts.

### Deeds

A deed is something one person (the **doer**) did for another (the **recipient**), with a short
description and a number of **points** from 1 to 100. The app offers a light-hearted guide to
points, from "1 point: buying a coffee" to "100 points: being there for someone through a really
tough time", with a separate guide for couples.

Either the doer or the recipient can record a deed. It counts only once **both agree**:

- A new deed is **pending** with the other person, who can **confirm** it, **decline** it, or
  **change its points**.
- Changing the points sends the deed back to the other side, who can confirm, decline or change them
  again; after three changes in all, the next person can only confirm or decline. At any moment
  exactly one of the two is waiting to act.
- The creator can **withdraw** a deed while it is pending with the other person.
- A confirmed deed is removed only if both agree: either person asks, and the other agrees.
- A deed records the day it happened, which leaderboards count by.

A deed's status (pending, confirmed, declined or withdrawn) is central: only confirmed deeds count
towards balances, leaderboards and achievements.

### Balances

Between any two friends, the **balance** is the confirmed points each has earned as doer for the
other, shown as who is ahead and by how much.

### Groups

A group is a named set of people with a leaderboard. The leaderboard ranks members by the points
they earned as doer in confirmed deeds with **other members of the same group**, so each group is
its own competition. People join by invitation, which they accept before joining:

- any member can invite one of their DeedLeague friends;
- the group's owner can share an **invite link**;
- when several members are friends with someone who is not in the group, the app **suggests**
  inviting them.

Each group has a **type**. There are two:

- **Friends**: an ordinary group, as described above.
- **Spouse**: a group of exactly two people, for a couple. A person can be in one spouse group at a
  time; it is joined only by a direct invitation between the two (no link, no suggestions). It leads
  with the balance between the two rather than a leaderboard, and has its own light-hearted points
  guide (topped by "letting them go on a weekend away with friends"). A deed the couple confirm
  while they share a spouse group is a **couple's deed** for good: it never counts on any other
  group's leaderboard, even after they leave the spouse group.

### Dashboard

A signed-in person's home view is their **dashboard**, which shows where they stand:

- **Totals**: the points and the number of deeds they have given (as doer) and received (as
  recipient), each drawn as an animated donut of given against received.
- **Spouse**: for someone in a spouse group, a donut of their points against their partner's, and a
  line of the running balance between the two over time.
- **Groups**: each of their friends groups with its leaderboard.

The same **date range** picker (all time, the last year, the last month, the last week) appears on
the dashboard, where it applies to every section, and on each group's leaderboard. Ranges are
rolling, up to today, and count each deed by the day it happened. Each view opens at all time.

### Achievements

Achievements reward patterns of confirmed deeds, such as first deeds, streaks and milestones. Which
achievements exist is decided in the achievements design.

## Target Users

Groups of friends, couples and families, mainly in the UK, who use Facebook and want a playful way to
notice and reward the things they do for each other. They use DeedLeague on their phones.

## Goals

- Make everyday kindness between friends visible and fun to keep score of.
- Keep every score agreed by both people it involves, so nobody can inflate it alone.
- Give groups a friendly competition through leaderboards, and couples a running balance.
- Show each person, at a glance, how much they give and receive.

## Non-Goals

- **Depending on Facebook for friendships.** Friendships are made and kept inside DeedLeague. The
  Facebook friend list is an optional source of suggestions only, so the app works fully without
  Meta's `user_friends` App Review or a person's consent to share their friends.
- **Horizontal scale.** DeedLeague runs as a single application instance on a single server. It is
  sized for friends and groups, not for high traffic; scaling out is a future decision, not a design
  constraint today.

## Tenets

- **Agreement over convenience.** Anything that affects a score needs both people's agreement, even
  when that costs an extra step.
- **Playful over precise.** Points are a game, not an accounting ledger; wording and design keep it
  light-hearted.
- **Private by default.** A deed is visible only to the two people in it and to the groups that show
  it, never publicly.

## System Design

### Stack

- **Backend:** Java 21 and Spring Boot, exposing a JSON API under `/api`, built with Gradle (via the
  Gradle wrapper).
- **Frontend:** a vanilla JavaScript single-page app, mobile-first, served as static files by the
  same Spring Boot application.
- **Database:** PostgreSQL. Schema changes are made only through versioned **Flyway** migrations
  (plain SQL files) that run on application start-up.
- **Local development and tests:** an embedded PostgreSQL 18 (real PostgreSQL binaries started by
  the build, from the `io.zonky.test` embedded-postgres artifacts), so neither a local PostgreSQL
  installation nor Docker is needed and every environment runs the same major version as production.
- **Authentication:** Facebook Login via Spring Security's OAuth2 client. Under `./gradlew bootRun`
  only, a development sign-in lets a developer sign in as made-up people without Facebook, and the
  local database starts with a small sample set of them, with friendships, groups and deeds; none of
  it is ever part of the built jar.
- **Configuration:** all secrets and settings, including branding (app name, colours), come from
  environment variables.

### Components

Each component below has its own design doc and EARS specs under `docs/intent/<component>/`.

| Component | Covers |
|---|---|
| [Infrastructure](intent/infrastructure/infrastructure-design.md) (`infrastructure`) | The Lightsail stack, the instance's first-boot setup, the environment file, and the procedures for changing and recovering the infrastructure. |
| [Platform](intent/platform/platform-design.md) (`platform`) | The Spring Boot application's foundation: build, configuration sources, the database connection and local embedded database, Flyway migrations, serving behind Caddy, and error and logging conventions. |
| [Accounts and sign-in](intent/accounts/accounts-design.md) (`accounts`) | Facebook Login, the DeedLeague user record created on first sign-in, sessions and sign-out. |
| [Web client](intent/web-client/web-client-design.md) (`web-client`) | The single-page app's shell: layout and navigation, branding from environment variables, and the visual style. |
| [Delivery pipeline](intent/delivery/delivery-design.md) (`delivery`) | GitHub Actions: building and testing on every push, and deploying the jar to the instance. |
| [Friends](intent/friends/friends-design.md) (`friends`) | Friendships, invite links and invitations (including the joining side of deed invitations), friend requests, suggestions, and connecting the Facebook friend list. |
| [Deeds](intent/deeds/deeds-design.md) (`deeds`) | Recording deeds, their statuses and the points negotiation, the points guide, and balances between friends. |
| [Groups](intent/groups/groups-design.md) (`groups`) | Group types (friends and spouse), membership, invitations and invite links, invitation suggestions, leaderboards, and the spouse points guide. |
| [Dashboard](intent/dashboard/dashboard-design.md) (`dashboard`) | The signed-in home view: given and received totals and donuts, the spouse donut and running balance, each group's leaderboard, and the date range picker. |
| [Achievements](intent/achievements/achievements-design.md) (`achievements`) | Which achievements exist, how they are earned from confirmed deeds, and how they are shown. |

### Hosting

DeedLeague runs on **AWS Lightsail** in **`eu-west-2` (London)**:

- **One Lightsail instance** (2 GB memory plan) runs:
  - **Caddy**, which terminates HTTPS with automatically renewed certificates and reverse-proxies
    to the app;
  - **the Spring Boot application** as a `systemd` service, serving both the single-page app and the
    API, so the UI and API share one origin.
- **A Lightsail managed PostgreSQL database** (standard plan, latest PostgreSQL major version
  Lightsail offers) holds all data. Its public mode is off, so it accepts connections only from
  Lightsail resources in the same region.

A Lightsail static IP is attached to the instance. The app's domain is `deedleague.com`; its DNS stays
at **Fasthosts**, where an `A` record points the domain at that IP.

```mermaid
flowchart LR
    U[Phone browser] -->|HTTPS| DNS[Fasthosts DNS]
    DNS --> IP[Lightsail static IP]
    subgraph LS[AWS Lightsail — eu-west-2]
        subgraph I[Lightsail instance]
            C[Caddy<br/>TLS + reverse proxy] --> A[Spring Boot app<br/>SPA + /api]
        end
        A --> P[(Lightsail managed<br/>PostgreSQL)]
    end
    IP --> C
    A <-->|OAuth2| FB[Facebook Login]
    GH[GitHub Actions] -->|build, test, deploy over SSH| A
```

### Provisioning

The AWS resources are declared in one **CloudFormation** template in the repository
(`infra/deedleague.yaml`) and deployed as a single stack named `deedleague` in `eu-west-2`. The
template declares:

- the Lightsail instance with the automatic daily snapshot add-on;
- the Lightsail static IP, attached to the instance;
- the Lightsail managed PostgreSQL database.

The instance's first-boot script, embedded in the template as user data, installs Java 21 and Caddy
and registers the application's `systemd` service.

Secrets are never in the template. The template does not set the database's master password, so
Lightsail generates one; it is read once with the AWS CLI after the stack is created and written,
with the Facebook App ID and secret, into a root-readable environment file on the instance that
`systemd` loads.

Every infrastructure change is made by editing the template and deploying it, previewed first as a
CloudFormation change set; resources are not changed by hand in the console. The IAM identity that
deploys the stack has CloudFormation and Lightsail permissions only, limited to `eu-west-2`, with no
IAM permissions.

### Deployment

GitHub Actions builds and tests the application on every push and every pull request into `main`.
When the tests pass on `main`, it copies the built jar to the instance over SSH and restarts the
`systemd` service, keeping the previous jar. If the app does not then answer, it puts the previous jar
back and the run fails. A restart causes a brief outage, which is acceptable at this scale. The SSH
deploy key lives in GitHub Actions secrets, and deploying stays switched off until the instance
exists.

### Backups

- The managed database takes automatic daily backups and supports restoring to any point in time
  within the last 7 days.
- Automatic daily Lightsail snapshots cover the instance, which holds no data beyond its
  configuration and environment file.

### Authentication

Users sign in only with **Facebook Login**, requesting only the `public_profile` permission, which
needs no Meta App Review. Separately and optionally, a signed-in person can let DeedLeague read their
Facebook friends who also use the app (the `user_friends` permission), which is used only to suggest
friends; it needs Meta App Review before people other than the Meta app's developers and testers can
use it. DeedLeague does not ask for or store email addresses. After the OAuth2 flow completes, the server issues its own session
cookie; the browser never holds Facebook tokens. Because the UI and API share one origin, the
session cookie can be `HttpOnly`, `Secure` and `SameSite=Lax` without any CORS configuration.

To run publicly, the Meta app needs a privacy-policy URL and a data-deletion URL or instructions,
and must be switched to Live mode. A person without a Facebook account cannot use DeedLeague.

## Key Design Decisions

| Decision | Choice | Alternatives considered | Rationale |
|---|---|---|---|
| Hosting | AWS Lightsail: one instance plus a managed database | Render web service with a persistent disk; managed AWS containers (App Runner or ECS Fargate) with RDS | Lightsail gives a fixed, low monthly cost with data transfer included. Render needs less operating work but keeps hosting off AWS; managed containers scale and deploy without downtime, but cost several times more and add infrastructure this app does not yet need. The cost is owning OS patching, Caddy and the service setup on the instance. |
| Provisioning | A CloudFormation template deployed with the AWS CLI | A scripted series of AWS CLI commands; AWS CDK in Java | The template records the intended end state, previews changes as change sets, detects drift and tears down cleanly, using only the AWS CLI. A command script records actions rather than state and drifts from the account. CDK's CLI needs Node.js, and its bootstrap creates IAM roles, which would require granting the deployer IAM permissions; Lightsail has only low-level CDK constructs, so CDK adds little here. |
| Region | `eu-west-2` (London) | `us-east-1` | The audience is mainly in the UK: lower latency, and personal data stays in the UK for UK GDPR. |
| Backend language | Java 21 and Spring Boot | Node.js and Express | Spring Boot provides OAuth2 login, sessions, data access and migrations as well-supported parts of one framework. The JVM needs more memory, so the instance is the 2 GB plan rather than the smallest. |
| Database engine | PostgreSQL | SQLite | PostgreSQL is the natural fit for Spring Data JPA and allows concurrent writes, unlike SQLite. |
| Database hosting | Lightsail managed PostgreSQL | PostgreSQL on the app instance; Amazon RDS for PostgreSQL; Aurora PostgreSQL | The managed database brings automatic backups and 7-day point-in-time restore without the instance needing storage credentials, and sits on the Lightsail network with no VPC peering. Running PostgreSQL on the instance costs nothing extra but risks losing up to a day of data and adds patching and backup work. RDS costs about the same but needs VPC peering to reach from Lightsail. Aurora has no small sizes (Serverless v2 either costs as much when kept warm or takes seconds to resume after pausing) and its high availability is not needed at this scale. Moving to RDS or Aurora later is a dump and restore with no code change. |
| Schema migrations | Flyway, with plain SQL migration files | Liquibase | Plain SQL is the easiest form to review, and Spring Boot runs Flyway on start-up without configuration. Liquibase's database-independent changelogs and rollbacks add little for an app that only ever runs on PostgreSQL. |
| Local and test database | Embedded PostgreSQL 18 started by the build | Testcontainers with Docker; a native PostgreSQL installation | Real PostgreSQL at the production major version with nothing to install. Docker gives exact production images but needs Docker Desktop running on every development machine; a native installation is manual setup and leaves one shared, long-lived database for tests. |
| UI hosting | Served by Spring Boot from the same origin as the API | S3 and CloudFront on a separate origin | One origin keeps the session cookie simple and needs no CORS; a separate CDN origin adds cost and cross-site cookie handling without benefit at this size. |
| Sign-in | Facebook Login only | Email and password; several social providers | One provider keeps account handling small and suits an audience already on Facebook. People without Facebook are excluded. |
| Friendships | Managed inside DeedLeague, with the Facebook friend list as an optional source of suggestions | Imported from Facebook via `user_friends`; no Facebook friend list at all | `user_friends` needs Meta App Review and returns only friends who already use the app, so friendships must not depend on it; as suggestions it still helps people find friends already here. |
| Finding friends | Personal invite links, deed invitations, and suggestions (friends of friends, Facebook friends) | Searching all users by name | Without emails or a full friend list, links are how new people arrive; suggestions find people already here. Search would let anyone find anyone, against private by default, and Facebook names are not unique. |
| Who records a deed | Either the doer or the recipient, and the other confirms | Only the doer, with the recipient confirming; only the recipient, as thanks, with no confirmation; anyone, with group members vouching | Either side can start, so neither forgetting nor modesty loses a deed, and confirmation means nobody scores alone. Recipient-only recording needs no confirmation but loses deeds the recipient forgets; open vouching invites inflation and makes friend balances secondary. |
| Disagreeing about points | Either side may change the points, sending the deed back, up to three changes in all | Accept or decline only; unlimited back and forth; either side free to edit | Lets people haggle playfully without starting again, while the limit stops a deed bouncing forever and both still agree to what counts. |
| Removing a confirmed deed | Only when both agree | Never; either person alone | Mistakes can be undone, but nobody can wipe out points the other earned. |
| Points range | 1 to 100, with a light-hearted guide | A small fixed scale (1 to 3); every deed worth 1 | A wide range lets a coffee and a week of looking after someone's pets differ, and the guide keeps values comparable between people. |
| Who deeds can be with | Friends only | Anyone sharing a group | Deeds and balances stay between people who have chosen each other. |
| Joining groups | Invitations from members to their friends, an owner's invite link, and suggestions from shared friendships | Request-and-approve; link only | Groups grow through real friendships, the link brings in people new to the app, and every invitation is accepted before joining. |
| Group types | Friends and spouse, with special rules only for spouse groups | Free labels; more types (family, work) | Couples are the clearest case needing different rules; more types can be added when a real difference in behaviour appears. |
| What a leaderboard counts | Points earned as doer in confirmed deeds between members of that group | All of a member's confirmed deeds, with anyone | Each group is its own competition, about what its members do for each other. Counting every deed would show the same score in every group and let deeds with outsiders decide it. |
| A couple's deeds on other leaderboards | Left out if confirmed while the two share a spouse group, for good | Left out while they currently share a spouse group, past deeds included | Scores never jump when a couple forms or splits; deeds from before or after still count. |
| Periods | One rolling date range picker (all time, last year, month, week), counted by the day a deed happened | Calendar periods (this week, this month); fixed tabs for each leaderboard | Rolling ranges always hold a full period of deeds, so a new month does not wipe a group's table to zeros; one picker keeps the dashboard consistent. |
| Home view | The dashboard | A separate dashboard page | Where a person stands is the first thing they want to see when they open the app. |

## Success Metrics

*(not yet specified)*

## Open Questions

*(none)*

## References

- [Linked-Intent Development](https://github.com/jszmajda/lid)
- [Facebook Login documentation](https://developers.facebook.com/docs/facebook-login/)
- [Amazon Lightsail managed databases](https://docs.aws.amazon.com/lightsail/latest/userguide/amazon-lightsail-databases.html)

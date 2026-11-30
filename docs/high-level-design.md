# High-Level Design: DeedLeague

DeedLeague is a mobile-first social app for tracking good deeds and kindness between friends,
with friend balances, group leaderboards and achievements.

## Problem

*(not yet specified)*

## Approach

*(not yet specified — the deed model, balances, leaderboards and achievements are still to be designed)*

## Target Users

*(not yet specified)*

## Goals

*(not yet specified)*

## Non-Goals

- **Facebook friend import.** DeedLeague does not read a user's Facebook friend list. Friendships
  are made inside DeedLeague, so the social graph never depends on Meta's `user_friends` App Review.
- **Horizontal scale.** DeedLeague runs as a single application instance on a single server. It is
  sized for friends and groups, not for high traffic; scaling out is a future decision, not a design
  constraint today.

## Tenets

*(not yet specified)*

## System Design

### Stack

- **Backend:** Java 21 and Spring Boot, exposing a JSON API under `/api`, built with Gradle (via the
  Gradle wrapper).
- **Frontend:** a vanilla JavaScript single-page app, mobile-first, served as static files by the
  same Spring Boot application.
- **Database:** PostgreSQL. Schema changes are made only through versioned migrations that run on
  application start-up.
- **Authentication:** Facebook Login via Spring Security's OAuth2 client.
- **Configuration:** all secrets and settings, including branding (app name, colours), come from
  environment variables.

### Hosting

DeedLeague runs on one **AWS Lightsail** instance in **`eu-west-2` (London)**, with a 2 GB memory
plan. Everything runs on that instance:

- **Caddy** terminates HTTPS with automatically renewed certificates and reverse-proxies to the app.
- **The Spring Boot application** runs as a `systemd` service. It serves both the single-page app and
  the API, so the UI and API share one origin.
- **PostgreSQL** runs locally on the same instance and accepts connections only from it.

A Lightsail static IP is attached to the instance. DNS stays at **Fasthosts**, where an `A` record for
the app's domain points at that IP.

```mermaid
flowchart LR
    U[Phone browser] -->|HTTPS| DNS[Fasthosts DNS]
    DNS --> IP[Lightsail static IP]
    subgraph LS[Lightsail instance — eu-west-2]
        C[Caddy<br/>TLS + reverse proxy] --> A[Spring Boot app<br/>SPA + /api]
        A --> P[(PostgreSQL)]
    end
    IP --> C
    A <-->|OAuth2| FB[Facebook Login]
    P -.->|nightly pg_dump| S3[(S3 bucket<br/>eu-west-2)]
    GH[GitHub Actions] -->|build, test, deploy over SSH| A
```

### Deployment

GitHub Actions builds and tests the application on every push to `main`. When the tests pass, it
copies the built jar to the instance over SSH and restarts the `systemd` service. A restart causes a
brief outage, which is acceptable at this scale. The SSH deploy key lives in GitHub Actions secrets.

Application secrets (database password, Facebook App ID and secret) are held on the instance in a
root-readable environment file loaded by `systemd`, never in the repository.

### Backups

- A nightly `pg_dump` is uploaded to a private S3 bucket in `eu-west-2`, with an S3 lifecycle rule
  expiring old dumps.
- Automatic daily Lightsail snapshots cover the whole instance.

The worst case is losing up to one day of data. This is accepted for the current scale; continuous
WAL archiving can be added later if that loss window becomes unacceptable.

### Authentication

Users sign in only with **Facebook Login**, requesting the `public_profile` and `email` permissions,
which need no Meta App Review. After the OAuth2 flow completes, the server issues its own session
cookie; the browser never holds Facebook tokens. Because the UI and API share one origin, the
session cookie can be `HttpOnly`, `Secure` and `SameSite=Lax` without any CORS configuration.

To run publicly, the Meta app needs a privacy-policy URL and a data-deletion URL or instructions,
and must be switched to Live mode. A person without a Facebook account cannot use DeedLeague.

## Key Design Decisions

| Decision | Choice | Alternatives considered | Rationale |
|---|---|---|---|
| Hosting | A single AWS Lightsail instance | Render web service with a persistent disk; managed AWS containers (App Runner or ECS Fargate) with RDS | Lightsail gives a fixed, low monthly cost with data transfer included and runs the whole stack on one box. Render needs less operating work but keeps hosting off AWS; managed containers scale and deploy without downtime, but cost several times more and add infrastructure this app does not yet need. The cost is owning OS patching, Caddy and the service setup. |
| Region | `eu-west-2` (London) | `us-east-1` | The audience is mainly in the UK: lower latency, and personal data stays in the UK for UK GDPR. |
| Backend language | Java 21 and Spring Boot | Node.js and Express | Spring Boot provides OAuth2 login, sessions, data access and migrations as well-supported parts of one framework. The JVM needs more memory, so the instance is the 2 GB plan rather than the smallest. |
| Database | PostgreSQL on the same instance | SQLite; Amazon RDS | PostgreSQL is the natural fit for Spring Data JPA and allows concurrent writes, unlike SQLite. Running it locally avoids RDS's monthly cost; moving to RDS later is a data dump and restore with no code change. |
| UI hosting | Served by Spring Boot from the same origin as the API | S3 and CloudFront on a separate origin | One origin keeps the session cookie simple and needs no CORS; a separate CDN origin adds cost and cross-site cookie handling without benefit at this size. |
| Sign-in | Facebook Login only | Email and password; several social providers | One provider keeps account handling small and suits an audience already on Facebook. People without Facebook are excluded. |
| Friendships | Managed inside DeedLeague | Imported from Facebook via `user_friends` | `user_friends` needs Meta App Review and returns only friends who already use the app, so the friend graph would depend on Meta's approval. |

## Success Metrics

*(not yet specified)*

## Open Questions

- **Infrastructure provisioning:** the Lightsail instance, static IP and S3 bucket are set up either
  by a scripted AWS CLI run or by infrastructure-as-code (CloudFormation or CDK).
- **Domain name** for the app.

## References

- [Linked-Intent Development](https://github.com/jszmajda/lid)
- [Facebook Login documentation](https://developers.facebook.com/docs/facebook-login/)

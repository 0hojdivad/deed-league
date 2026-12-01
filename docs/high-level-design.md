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

GitHub Actions builds and tests the application on every push to `main`. When the tests pass, it
copies the built jar to the instance over SSH and restarts the `systemd` service. A restart causes a
brief outage, which is acceptable at this scale. The SSH deploy key lives in GitHub Actions secrets.

### Backups

- The managed database takes automatic daily backups and supports restoring to any point in time
  within the last 7 days.
- Automatic daily Lightsail snapshots cover the instance, which holds no data beyond its
  configuration and environment file.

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
| Hosting | AWS Lightsail: one instance plus a managed database | Render web service with a persistent disk; managed AWS containers (App Runner or ECS Fargate) with RDS | Lightsail gives a fixed, low monthly cost with data transfer included. Render needs less operating work but keeps hosting off AWS; managed containers scale and deploy without downtime, but cost several times more and add infrastructure this app does not yet need. The cost is owning OS patching, Caddy and the service setup on the instance. |
| Provisioning | A CloudFormation template deployed with the AWS CLI | A scripted series of AWS CLI commands; AWS CDK in Java | The template records the intended end state, previews changes as change sets, detects drift and tears down cleanly, using only the AWS CLI. A command script records actions rather than state and drifts from the account. CDK's CLI needs Node.js, and its bootstrap creates IAM roles, which would require granting the deployer IAM permissions; Lightsail has only low-level CDK constructs, so CDK adds little here. |
| Region | `eu-west-2` (London) | `us-east-1` | The audience is mainly in the UK: lower latency, and personal data stays in the UK for UK GDPR. |
| Backend language | Java 21 and Spring Boot | Node.js and Express | Spring Boot provides OAuth2 login, sessions, data access and migrations as well-supported parts of one framework. The JVM needs more memory, so the instance is the 2 GB plan rather than the smallest. |
| Database engine | PostgreSQL | SQLite | PostgreSQL is the natural fit for Spring Data JPA and allows concurrent writes, unlike SQLite. |
| Database hosting | Lightsail managed PostgreSQL | PostgreSQL on the app instance; Amazon RDS for PostgreSQL; Aurora PostgreSQL | The managed database brings automatic backups and 7-day point-in-time restore without the instance needing storage credentials, and sits on the Lightsail network with no VPC peering. Running PostgreSQL on the instance costs nothing extra but risks losing up to a day of data and adds patching and backup work. RDS costs about the same but needs VPC peering to reach from Lightsail. Aurora has no small sizes (Serverless v2 either costs as much when kept warm or takes seconds to resume after pausing) and its high availability is not needed at this scale. Moving to RDS or Aurora later is a dump and restore with no code change. |
| UI hosting | Served by Spring Boot from the same origin as the API | S3 and CloudFront on a separate origin | One origin keeps the session cookie simple and needs no CORS; a separate CDN origin adds cost and cross-site cookie handling without benefit at this size. |
| Sign-in | Facebook Login only | Email and password; several social providers | One provider keeps account handling small and suits an audience already on Facebook. People without Facebook are excluded. |
| Friendships | Managed inside DeedLeague | Imported from Facebook via `user_friends` | `user_friends` needs Meta App Review and returns only friends who already use the app, so the friend graph would depend on Meta's approval. |

## Success Metrics

*(not yet specified)*

## Open Questions

*(none at present)*

## References

- [Linked-Intent Development](https://github.com/jszmajda/lid)
- [Facebook Login documentation](https://developers.facebook.com/docs/facebook-login/)
- [Amazon Lightsail managed databases](https://docs.aws.amazon.com/lightsail/latest/userguide/amazon-lightsail-databases.html)

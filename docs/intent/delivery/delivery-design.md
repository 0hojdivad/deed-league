---
parent: high-level-design
prefix: DLV
---

# Delivery pipeline

## Context and Design Philosophy

The **delivery pipeline** is one GitHub Actions workflow that builds and tests DeedLeague, and deploys
it to the Lightsail instance when `main` changes. It relies on what the infrastructure design sets up
on the instance: the `deploy` account, its key, and the few privileged commands it may run.

Three principles:

- **Nothing reaches the instance untested.** Deploying always follows a full `./gradlew build` of
  the same commit, in the same run.
- **A bad deployment undoes itself.** If the app does not come back after a restart, the previous
  jar goes back in and the run fails, so the site is down for minutes at most and someone is told.
- **The pipeline holds as little power as possible.** The deploy key can only replace the jar and
  restart the service; host keys are pinned, so the pipeline never trusts an instance it has not
  been told about.

## The workflow

One workflow file, `.github/workflows/build-and-deploy.yml`, with two jobs.

### Build

Runs on every push to any branch, on every pull request into `main` that comes from another
repository (a fork), and when started by hand, so every commit is built once: a pull request from a
branch of this repository shows the check of that branch's push run. On
GitHub's Ubuntu runner it checks out the commit, sets up Java 21 and Gradle (with Gradle's cache),
and runs `./gradlew build`, which compiles and runs every test, including the browser tests (the
runner has Google Chrome) and the embedded PostgreSQL ones. If the build fails, the test reports are
kept with the run for a week, so a failure can be read without running it again. On `main` and when
started by hand, the built jar is kept with the run, for the deploy job.

A pull request therefore shows a pass or fail check before it is merged.

### Deploy

Runs after a successful build, for a push to `main` or a run started by hand, and only while the
repository variable `DEPLOY_ENABLED` is `true`; otherwise it is skipped, not failed, so the workflow
can exist before the instance does. One deployment runs at a time: the one in progress always
finishes, and of those waiting only the newest runs after it. An automatic deployment whose commit is
no longer the head of `main` is skipped, so a slower build of an older commit can never deploy over a
newer one. The deploy job stops after 15 minutes and the build job after 45, and every SSH connection
gives up after 30 seconds, so nothing hangs for hours.

It runs the script `delivery/deploy-app.sh`, which does every step so the steps can be tested apart
from GitHub:

1. Connects to the instance as `deploy`, checking the host key against the pinned one; a host key
   that does not match stops the deployment before anything is copied.
2. Uploads the jar to `/home/deploy/app.jar`.
3. If an app jar is installed, keeps it as the previous jar.
4. Installs the new jar and restarts the service.
5. **Health check**: asks the app's public address, `GET <APP_URL>/api/me`, every 5 seconds for up to
   2 minutes, and counts it healthy on a `401` answer (the app is up and answering, with nobody
   signed in).
6. If it is not healthy and there is a previous jar, **rolls back**: puts the previous jar back,
   restarts, and checks health again. The run fails either way, saying whether the rollback brought
   the site back.

A failed run is reported by GitHub's usual notification to whoever pushed.

### Deploying an earlier commit

Starting the workflow by hand takes the commit to deploy (a branch, tag or commit; `main` by
default). It reaches the scripts only as an environment variable, never written into a script line,
so a crafted input cannot run commands. The run builds and tests that commit, then deploys it as usual. This is how to go back to an
earlier version deliberately, or to deploy after the instance has been replaced.

## Settings

| Name | Kind | Holds |
|---|---|---|
| `DEPLOY_SSH_KEY` | secret | The private half of the deploy key, whose public half is the stack's `DeploySshPublicKey`. |
| `DEPLOY_KNOWN_HOSTS` | secret | The instance's SSH host key line, as `ssh-keyscan` writes it, checked on every connection. |
| `DEPLOY_HOST` | variable | The instance's address (its static IP). |
| `APP_URL` | variable | The app's public address, `https://deedleague.com`. |
| `DEPLOY_ENABLED` | variable | `true` to deploy; anything else skips the deploy job. |

None is in the repository. Only the deploy job is given the secrets, and the workflow's jobs may only
read the repository, so code under test in a pull request never runs with the deploy key. When the
instance is replaced, the operator updates `DEPLOY_KNOWN_HOSTS`
with the new host key (the infrastructure design's replacement steps) and then deploys by hand.

## Actions used

Only GitHub's own actions and Gradle's official one: `actions/checkout`, `actions/setup-java`,
`gradle/actions/setup-gradle`, `actions/upload-artifact` and `actions/download-artifact`, each pinned
to a full commit, so a changed tag cannot change what runs. Copying and connecting use the runner's
own OpenSSH; no third-party SSH action holds the key.

## Testing the pipeline

`delivery/deploy-app.sh` is tested like the infrastructure scripts, against stand-in `ssh`, `scp`
and `curl` commands that record their calls and answer as each test needs. The workflow file is
checked for its triggers, jobs, conditions, permissions and pinned actions. Neither test reaches
GitHub or the instance.

## Dependencies on other components

- **Infrastructure.** The `deploy` account and its privileged commands, which this pipeline needs
  to include keeping and restoring the previous jar (see the infrastructure design); the static IP;
  and the host key, which this pipeline pins.
- **Platform.** `./gradlew build` produces the one executable jar.
- **Accounts.** `GET /api/me` answers `401` to someone not signed in, which the health check relies
  on.

## Decisions & Alternatives

| Decision | Chosen | Alternatives Considered | Rationale |
|---|---|---|---|
| When to build | Every push, and pull requests from forks | Pull requests and `main` only; every push and every pull request | Every branch gets feedback and every commit is built once; building both a branch's push and its pull request would run every build twice. Runs are free for a public repository. |
| Starting a deployment | Automatically on `main` after a passing build, or by hand for any commit | By hand only | Merging is already the decision to ship; the manual run covers going back to an earlier version. |
| After restarting | Health check, then rollback to the previous jar if it fails | Health check only; no check | A broken release should not leave the site down until someone notices. Keeping the previous jar needs two more commands for the `deploy` account. |
| Health check | `GET /api/me` through the public address, healthy on `401` | A dedicated health endpoint; checking on the instance itself | It proves the whole path (DNS, Caddy, TLS, the app and its database) with an endpoint that already exists. |
| Switching deployment off | Repository variable `DEPLOY_ENABLED` | Leaving the deploy job out until the instance exists | The whole pipeline can be reviewed and merged now, and turned on with one setting. |
| Deployment steps | A tested script, `delivery/deploy-app.sh`, called by the workflow | Steps written inline in the workflow | The steps, including rollback, can be tested without GitHub or an instance. |
| Host keys | Pinned in a secret | Accepting whatever key the host offers | An unpinned first connection could hand the jar and the deploy key's session to an impostor. |
| Actions | GitHub's and Gradle's own, pinned to commits | Marketplace SSH and deploy actions | Fewer parties near the deploy key; a pinned commit cannot change under us. |

## Open Questions & Future Decisions

### Deferred

1. **Deploying without an outage.** Starting the new version before stopping the old would need two
   app instances or a port swap; the brief restart outage is accepted for now.
2. **Database migrations that cannot run alongside the old version.** Flyway runs on start-up, so a
   rolled-back jar meets a database already migrated forward. Every migration so far only adds, which
   the older jar ignores; a migration that removes or renames would need a deployment plan of its
   own.

## References

- [High-level design](../../high-level-design.md)
- [Infrastructure design](../infrastructure/infrastructure-design.md)
- [GitHub Actions documentation](https://docs.github.com/actions)

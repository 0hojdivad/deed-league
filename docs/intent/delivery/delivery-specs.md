# Delivery pipeline — EARS Specs

Design: [delivery-design.md](delivery-design.md)

"The workflow" means `.github/workflows/build-and-deploy.yml`. "The deploy script" means
`delivery/deploy-app.sh`, which the workflow's deploy job runs. "The instance" is the Lightsail app
instance at `DEPLOY_HOST`, reached as the `deploy` user. "Healthy" means `GET <APP_URL>/api/me`
answers `401`. Names in capitals are the repository's GitHub Actions secrets and variables.

## Building

- [x] **DLV-BUILD-001**: The workflow shall run its build job on every push to any branch, on every pull request into `main` whose head is in another repository (a fork), and when started by hand; a pull request whose head is a branch of this repository shall not start a second build.
- [x] **DLV-BUILD-002**: The build job shall check out the commit being built, set up Java 21 and Gradle, and run `./gradlew build` on GitHub's Ubuntu runner.
- [x] **DLV-BUILD-003**: If `./gradlew build` fails, then the build job shall fail and keep the test reports with the run for 7 days.
- [x] **DLV-BUILD-004**: When the build passes for a push to `main` or a run started by hand, the build job shall keep the built jar with the run for the deploy job.

## Deploying

- [x] **DLV-DEPLOY-001**: The workflow shall run its deploy job only after the build job has passed, only for a push to `main` or a run started by hand, and only while the variable `DEPLOY_ENABLED` is `true`; otherwise the deploy job shall be skipped, not failed.
- [x] **DLV-DEPLOY-002**: The workflow shall run at most one deploy job at a time: the one in progress always finishes, and of the deploy jobs waiting only the newest runs after it.
- [x] **DLV-DEPLOY-005**: If an automatic deploy job's commit is no longer the head of `main` when the job starts, then the deploy job shall skip deploying and succeed, saying so; a run started by hand always deploys its commit.
- [x] **DLV-DEPLOY-003**: When started by hand, the workflow shall take the commit to build and deploy as an input (a branch, tag or commit), `main` by default.
- [x] **DLV-DEPLOY-004**: The deploy job shall run the deploy script with the built jar, `DEPLOY_HOST`, `APP_URL`, the key from `DEPLOY_SSH_KEY` and the host key from `DEPLOY_KNOWN_HOSTS`, and fail when the script fails.

## The deploy script

- [x] **DLV-SCRIPT-001**: The deploy script shall connect to the instance as `deploy` only with the given key, checking the host key against the given known-hosts line alone and refusing any other, giving up on a connection after 30 seconds, and shall stop with a failure, before copying anything, if the host key does not match.
- [x] **DLV-SCRIPT-002**: The deploy script shall upload the jar to `/home/deploy/app.jar`.
- [x] **DLV-SCRIPT-003**: When `/opt/deedleague/app.jar` exists on the instance, the deploy script shall copy it to `/opt/deedleague/app.previous.jar` (with the privileged `install` command) before installing the new jar.
- [x] **DLV-SCRIPT-004**: The deploy script shall install the uploaded jar as `/opt/deedleague/app.jar` and then run `systemctl restart deedleague`, each through `sudo` with exactly the command the instance allows.
- [x] **DLV-SCRIPT-005**: After restarting, the deploy script shall request `GET <APP_URL>/api/me` every 5 seconds until it answers `401` or 2 minutes have passed, and succeed when it answers `401`.
- [x] **DLV-SCRIPT-006**: If the app is not healthy within 2 minutes and a previous jar was kept, then the deploy script shall install `/opt/deedleague/app.previous.jar` as `/opt/deedleague/app.jar`, restart the service, check health again in the same way, and fail, saying whether the rollback made the app healthy.
- [x] **DLV-SCRIPT-007**: If the app is not healthy within 2 minutes and no previous jar was kept, then the deploy script shall fail, saying that there was nothing to roll back to.
- [x] **DLV-SCRIPT-008**: If any step before the health check fails, then the deploy script shall stop at once with a failure naming the step.
- [x] **DLV-SCRIPT-009**: The deploy script shall never print the private key, and shall delete the key and known-hosts files it wrote when it ends, whether it succeeds or fails.

## The workflow file

- [x] **DLV-WF-001**: The workflow shall use only `actions/checkout`, `actions/setup-java`, `gradle/actions/setup-gradle`, `actions/upload-artifact` and `actions/download-artifact`, each pinned to a full 40-character commit.
- [x] **DLV-WF-002**: The workflow shall grant its jobs only `contents: read` permission.
- [x] **DLV-WF-003**: The workflow shall pass secrets only to the deploy job, never to the build job, so a pull request's code never runs with them.
- [x] **DLV-WF-004**: The workflow shall pass the commit input of a run started by hand to its scripts only through an environment variable, never written into a script line.
- [x] **DLV-WF-005**: The workflow shall stop its build job after 45 minutes and its deploy job after 15 minutes.

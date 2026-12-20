---
parent: high-level-design
prefix: INFRA
---

# Infrastructure

## Context and Design Philosophy

This component is DeedLeague's AWS footprint: the CloudFormation stack that declares the Lightsail
resources, the first-boot setup that turns a fresh instance into an application host, and the
procedures for changing, re-creating and tearing down that footprint. It ends where the application
begins: it provides a host on which the `deedleague` service can run and a database it can reach,
but it does not build or ship the application. The GitHub Actions pipeline that delivers the jar
is a separate component that relies on the deploy access defined here.

Three principles shape it:

- **The template is the source of truth.** Everything AWS holds for DeedLeague is declared in
  `infra/deedleague.yaml`. Changes go through the template, never the console.
- **The instance is disposable; the database is not.** The instance holds no data. It can be
  replaced at any time by re-creating it from the template and re-writing its environment file.
  The database holds everything that matters and is protected from accidental deletion.
- **Secrets never touch the repository or the template.** Secret values reach the instance only
  through a one-off, interactive step run by a person.

## Resources

The stack is named `deedleague` and is deployed in `eu-west-2`. All resources sit in availability
zone `eu-west-2a`, so the instance and the database are in the same zone.

| Logical resource | CloudFormation type | Key settings |
|---|---|---|
| App instance | `AWS::Lightsail::Instance` | Bundle `small_3_0` (2 GB memory, 2 vCPUs, 60 GB disk, public IPv4); blueprint `ubuntu_24_04`; automatic daily snapshot add-on at 01:00 UTC (clear of the 04:00 UTC patch reboot); firewall described under *Network access* |
| Static IP | `AWS::Lightsail::StaticIp` | Attached to the app instance |
| Database | `AWS::Lightsail::Database` | Bundle `micro_2_0` (1 GB memory, 40 GB encrypted storage); blueprint `postgres_18`; public mode off; automated backups on, backup window 02:00–02:30 UTC; maintenance window Sundays 03:30–04:00 UTC; master database name `deedleague`; master username `deedleague`; no master password in the template |

At list prices this is about $12 per month for the instance and $15 per month for the database.

### Resource names and instance generations

Lightsail resources require explicit names, and CloudFormation cannot replace a resource that has a
fixed custom name. The instance's name therefore includes a **generation** number supplied as a
stack parameter: `deedleague-app-<generation>`. A change that requires a new instance (for example,
changing its first-boot script) is made together with incrementing the generation. CloudFormation
then creates the new instance, moves the static IP to it and deletes the old one. The static IP is
named `deedleague-ip` and the database `deedleague-db`; neither ever needs replacing in normal
operation.

### Stack parameters

| Parameter | Purpose |
|---|---|
| `InstanceGeneration` | Integer appended to the instance name (see above). |
| `DomainName` | The app's public domain, written into the Caddy configuration. |
| `AdminSshPublicKey` | The operator's SSH public key, for the `ubuntu` admin account. |
| `DeploySshPublicKey` | The GitHub Actions deploy key's public half, for the `deploy` account. |

`DomainName` has no default and must be non-empty, so the stack is created only once a domain
exists; without one Caddy cannot obtain a certificate and Facebook Login cannot work.

The parameter values live in the committed file `infra/deedleague-params.json`, which
`infra/deploy.sh` passes to every deployment, so each change (such as a generation bump) is reviewed
and recorded in git. Public keys are not secrets, so they are plain parameters. No parameter carries
a secret.

## Network access

The instance firewall opens exactly three TCP ports, each to all IPv4 and IPv6 addresses:

| Port | Use |
|---|---|
| 22 | SSH, for the operator and for GitHub Actions deployments. Password login is disabled; only keys are accepted: `AdminSshPublicKey` and Lightsail's default key pair for `ubuntu`, and `DeploySshPublicKey` for `deploy`. |
| 80 | Caddy, for HTTPS certificate issuance (ACME HTTP challenge) and redirecting to HTTPS. |
| 443 | Caddy, serving the app over HTTPS. |

The Spring Boot application listens only on `127.0.0.1:8080`, so it is reachable only through
Caddy. The database is reachable only from Lightsail resources in `eu-west-2`, because its public
mode is off. The app connects to it with TLS required (`sslmode=require`): the connection is
encrypted, but the server certificate is not verified against a certificate authority.

## Instance first-boot setup

The instance's user data is a shell script that runs once, as root, on first boot. It:

1. Applies all pending package updates.
2. Enables Ubuntu's unattended security upgrades, with automatic reboot when an upgrade requires
   one, at 04:00 UTC. The system time zone stays UTC, so logs and the application's default time
   zone are UTC.
3. Installs the Java 21 runtime (`openjdk-21-jre-headless`) from Ubuntu's repositories.
4. Installs Caddy from Caddy's official package repository.
5. Writes `/etc/caddy/Caddyfile` to serve `DomainName` over HTTPS and reverse-proxy every request
   to `127.0.0.1:8080`.
6. Creates a system user `deedleague` (no login shell) that the application runs as, and the
   directories `/opt/deedleague` (the jar) and `/etc/deedleague` (the environment file).
7. Installs the systemd unit `deedleague.service`, which runs `/opt/deedleague/app.jar` as the
   `deedleague` user, loads `/etc/deedleague/deedleague.env`, binds the app to `127.0.0.1:8080` and
   restarts it on failure. The unit is enabled but carries start conditions requiring both
   `/opt/deedleague/app.jar` and `/etc/deedleague/deedleague.env` to exist, so on a fresh instance
   it stays inactive instead of failing repeatedly, and starts once both are in place.
8. Creates the `deploy` user, authorizes `DeploySshPublicKey` for it, and grants it exactly four
   privileged commands through a sudoers rule, with no other arguments permitted:
   - `install -o root -g root -m 0644 /opt/deedleague/app.jar /opt/deedleague/app.previous.jar`
     (keep the installed jar as the previous one)
   - `install -o root -g root -m 0644 /home/deploy/app.jar /opt/deedleague/app.jar` (install a new
     jar)
   - `install -o root -g root -m 0644 /opt/deedleague/app.previous.jar /opt/deedleague/app.jar`
     (put the previous jar back)
   - `systemctl restart deedleague`

   A deployment uploads the jar to `/home/deploy/app.jar`, keeps the installed one, installs the new
   one and restarts; if the app does not come back, it puts the previous one back and restarts again
   (see the delivery design).
9. Authorizes `AdminSshPublicKey` for the `ubuntu` user.
10. Writes a completion marker, `/var/lib/deedleague/bootstrap-complete`, as its final step, so an
    operator can tell that setup finished.

The script never reboots the instance itself. If the first-boot updates include a new kernel, the
next 04:00 UTC unattended-upgrade reboot picks it up.

Because Lightsail runs user data only on first boot, changing the script means a new instance: the
script change ships with an incremented `InstanceGeneration`.

If the completion marker is missing a few minutes after the instance starts, setup failed part-way.
The operator reads `/var/log/cloud-init-output.log` to find the cause, fixes the script, and
replaces the instance by incrementing `InstanceGeneration`; a half-configured instance is never
repaired by hand.

## Secrets and the environment file

The application reads its configuration from `/etc/deedleague/deedleague.env`, owned by root, mode
`0600`, loaded by systemd. It holds:

| Variable | Source |
|---|---|
| `SPRING_DATASOURCE_URL` | The database endpoint from the stack, as `jdbc:postgresql://<endpoint>:5432/deedleague?sslmode=require` |
| `SPRING_DATASOURCE_USERNAME` | `deedleague` |
| `SPRING_DATASOURCE_PASSWORD` | Generated by Lightsail; read with `aws lightsail get-relational-database-master-user-password` |
| `FACEBOOK_CLIENT_ID`, `FACEBOOK_CLIENT_SECRET` | The Meta developer app, entered by the operator |
| Branding variables | Entered by the operator; their names are defined by the application |

The file is written by `infra/write-env.sh`, which the operator runs on their own machine after the
stack is created and again after any instance replacement. The script reads the database endpoint
and password with the AWS CLI, prompts for the remaining values without echoing them, and streams
the assembled file over SSH directly into place on the instance. It writes nothing to the local
disk and prints no secret values. The repository's `.env.example` lists the name of every variable
in the environment file, without secret values; the script prompts for each listed variable it does
not derive from the stack, so adding a variable to `.env.example` is enough for the script to ask
for it. The script prompts for every value on every run; it never reads the existing file back
from the instance. When the application jar is already installed, the script restarts the
`deedleague` service after writing the file, so new values take effect immediately.

## Changing the infrastructure

Every change follows the same path:

1. Edit `infra/deedleague.yaml`.
2. Create a change set without executing it
   (`aws cloudformation deploy --no-execute-changeset ...`).
3. Review the change set, paying particular attention to any resource marked for replacement.
4. Execute the change set.

`infra/deploy.sh` wraps steps 2–4: it shows each resource change, marking replacements, and
executes only after confirmation. A declined change set is deleted, and a change set with no
changes is reported without prompting. The procedures in this document are written up for
operators in the runbook `infra/README.md`. Drift between the
template and the account is checked with CloudFormation drift detection.

The first creation of the stack uses the same path; afterwards, the operator points the Fasthosts
`A` record at the static IP and runs `infra/write-env.sh`.

### Replacing the instance

After a change set that replaces the instance has executed, the new instance has no environment
file, no application jar and a new SSH host key. The app is down until the operator:

1. confirms the first-boot completion marker exists;
2. runs `infra/write-env.sh` against the new instance;
3. updates the instance's SSH host key wherever deployments verify it (owned by the deployment
   pipeline component);
4. triggers a deployment, which installs the jar and starts the service.

This outage is accepted; instance replacement is rare and planned.

### Recovering from a failed first creation

If the first creation of the stack fails and rolls back, the retained database `deedleague-db` is
left behind, empty, and its name blocks the next attempt. Before retrying, the operator confirms
the stack no longer exists and deletes the leftover database with
`aws lightsail delete-relational-database --relational-database-name deedleague-db --skip-final-snapshot`.
This step applies only when no stack has ever completed creation, so the database cannot hold data.

## Teardown and data protection

The database carries `DeletionPolicy: Retain` and `UpdateReplacePolicy: Retain`. Deleting the stack,
or a template change that would replace the database, therefore leaves the existing database in
place. Removing the database is always a separate, deliberate step: take a final snapshot, then
delete it with the AWS CLI. The instance and static IP are deleted with the stack.

## Decisions & Alternatives

| Decision | Chosen | Alternatives Considered | Rationale |
|---|---|---|---|
| Instance plan | `small_3_0`: 2 GB, public IPv4, $12/month | `micro_3_0` (1 GB, $7); IPv6-only plans | The JVM plus Caddy and the OS fit 2 GB with headroom; 1 GB would need tight heap limits. IPv6-only plans have no public IPv4 address, which many mobile networks and Facebook's OAuth callbacks still need. |
| Database plan | `micro_2_0`: 1 GB, $15/month, single zone | High-availability plans (double the price) | Automated backups with point-in-time restore cover data safety. Standby failover is not needed at friends-and-groups scale. |
| PostgreSQL version | 18, the current default major version | Earlier supported versions (13–17) | A new project starts on the newest version to defer the next major upgrade as long as possible. |
| OS image | Ubuntu 24.04 LTS | Amazon Linux 2023; Debian | LTS support to 2029, Java 21 in the standard repositories, and Caddy publishes official Ubuntu packages. |
| Instance replacement | A generation number in the instance name | Leaving names fixed and replacing by hand; letting CloudFormation generate names | CloudFormation cannot replace fixed-name resources, and Lightsail requires names. A generation number keeps replacement inside the normal change-set path, and the static IP moves with it. |
| SSH keys | Public keys passed as stack parameters and authorized by the first-boot script | Lightsail key pairs imported with the CLI | Keeps all key configuration in the template and lets the deploy key live on a separate, restricted account; Lightsail key pairs cover only the admin account. |
| Lightsail's default key pair | Left authorized for `ubuntu` alongside `AdminSshPublicKey` | Replacing `ubuntu`'s authorized keys so only `AdminSshPublicKey` remains | Lightsail authorizes its default key pair on every instance, and the account owner can download it from the Lightsail console, so it remains a way in if the admin key is lost. It is guarded by access to the AWS account, which already controls the instance. |
| SSH exposure | Port 22 open to all addresses, key-only login | Restricting port 22 to fixed addresses | GitHub Actions runners use changing addresses, so a fixed allow-list would block deployments. Key-only login on a disposable host is acceptable at this scale. |
| Deploy privileges | A dedicated `deploy` user allowed only to replace the jar (keeping the previous one, and putting it back) and restart the service | Deploying as the `ubuntu` admin account | A leaked deploy key then cannot administer the host; at worst it can swap between the two jars and restart. |
| Database user | The app connects as the master user | A separate least-privilege application role | Schema migrations run from the app and need DDL rights, so a separate role adds setup without restricting much at this scale. |
| Secret delivery | Operator-run script streaming the environment file over SSH | AWS Secrets Manager or SSM Parameter Store read at start-up | Lightsail instances cannot assume IAM roles, so reading a managed secret store would itself need a stored AWS key on the instance. |
| Database deletion protection | `DeletionPolicy` and `UpdateReplacePolicy` set to `Retain` | `Delete` (the default) | Deleting the stack or replacing the database by mistake would otherwise destroy all data with no final snapshot. |
| OS patching | Unattended security upgrades with automatic reboot at 04:00 UTC, system time zone left at UTC | Manual patching; rebooting at 04:00 UK time | Keeps the internet-facing host patched without operator action; a brief night-time outage is acceptable. A UK-local reboot time would require setting the system time zone to Europe/London, which would also shift logs and the application's default time zone. |
| Stack parameter values | A committed file, `infra/deedleague-params.json` | Prompting on each deployment | No value is secret, so committing them makes every change reviewable and recorded. |
| Database TLS | `sslmode=require` | `sslmode=verify-full` with the AWS certificate-authority bundle | Traffic stays inside Lightsail's network; verifying the certificate adds a CA bundle to the instance that must be kept current. |

## Open Questions & Future Decisions

### Deferred

1. **Database password rotation.** How and when the Lightsail-generated master password is changed,
   and how the environment file is refreshed afterwards, is not designed yet.
2. **Monitoring and alerting.** Not designed yet. Candidates are Lightsail metric alarms for
   instance CPU and status checks, and database CPU and free storage.

## References

- [AWS::Lightsail::Instance](https://docs.aws.amazon.com/AWSCloudFormation/latest/UserGuide/aws-resource-lightsail-instance.html)
- [AWS::Lightsail::Database](https://docs.aws.amazon.com/AWSCloudFormation/latest/UserGuide/aws-resource-lightsail-database.html)
- [AWS::Lightsail::StaticIp](https://docs.aws.amazon.com/AWSCloudFormation/latest/UserGuide/aws-resource-lightsail-staticip.html)
- [Caddy installation on Debian/Ubuntu](https://caddyserver.com/docs/install#debian-ubuntu-raspbian)

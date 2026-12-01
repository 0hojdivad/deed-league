# DeedLeague infrastructure runbook

How to create, change, recover and tear down DeedLeague's AWS footprint. The design and its
rationale are in [`docs/intent/infrastructure/infrastructure-design.md`](../docs/intent/infrastructure/infrastructure-design.md);
the requirements are in [`infrastructure-specs.md`](../docs/intent/infrastructure/infrastructure-specs.md).

## What is here

| File | Purpose |
|---|---|
| `deedleague.yaml` | The CloudFormation template: the app instance `deedleague-app-<generation>`, the static IP `deedleague-ip` and the database `deedleague-db`, all in `eu-west-2a`. The instance's first-boot script is its `UserData`. |
| `deedleague-params.json` | The stack parameter values. Committed, and never holds a secret. |
| `deploy.sh` | Applies the template through a reviewed change set. |
| `write-env.sh` | Writes `/etc/deedleague/deedleague.env` on the instance from the database and your answers. |

The stack is named `deedleague` and lives in `eu-west-2` (London). Change AWS resources only
through the template, never the console. Check for drift with CloudFormation drift detection:

```bash
aws cloudformation detect-stack-drift --region eu-west-2 --stack-name deedleague
```

### Prerequisites

- The AWS CLI v2, with credentials for the DeedLeague account.
- Bash (Git Bash on Windows) and an SSH client.
- Your SSH private key whose public half is `AdminSshPublicKey` in `deedleague-params.json`.

### Template conventions

- Intrinsic functions use the long form (`Fn::Sub`, `Ref`), so the template parses as plain YAML.
- The first-boot script writes each configuration file with `cat > /path <<'EOF' ... EOF`.
- The first-boot script passes through `Fn::Sub`, so it must not use `${...}` for shell variables:
  `${Name}` is substituted with a stack parameter. Write shell variables as `$name`.

The tests in `src/test/java/deedleague/infra` rely on these conventions. Run them with
`./gradlew test`. `./gradlew awsTest` also validates the template with the CloudFormation API.

## Changing the infrastructure

1. Edit `deedleague.yaml` (or `deedleague-params.json`) and commit the change.
2. Run `infra/deploy.sh`. It creates a change set from the committed template and parameter file
   and lists each resource change. A change that replaces a resource is marked **REPLACES**.
3. Review the list. Pay particular attention to replacements: the database must never be marked
   for replacement.
4. Type `yes` to execute it. Any other answer deletes the change set and leaves the stack unchanged.

If the template and parameters already match the stack, the script reports no changes and exits.

## First creation of the stack

The stack can be created only once the domain exists, because `DomainName` must not be empty.

1. Fill in `deedleague-params.json`: `InstanceGeneration` `1`, the `DomainName`, and the two SSH
   public keys. Commit it.
2. Run `infra/deploy.sh` and confirm the `CREATE` change set. Creating the database takes about
   15 minutes.
3. Find the static IP address:

   ```bash
   aws lightsail get-static-ip --region eu-west-2 --static-ip-name deedleague-ip --query staticIp.ipAddress --output text
   ```

4. In Fasthosts, point the domain's **A record** at that address. Caddy obtains the HTTPS
   certificate once DNS resolves to the instance.
5. Wait for the first-boot setup to finish (see *Checking the first boot*).
6. Run `infra/write-env.sh` and answer its prompts. The values are not echoed.
7. Deploy the application through the deployment pipeline. The service starts once both the jar
   and the environment file are in place.

## Checking the first boot

The first-boot script writes `/var/lib/deedleague/bootstrap-complete` as its final action. It usually
finishes within a few minutes of the instance starting.

```bash
ssh ubuntu@<static-ip> test -f /var/lib/deedleague/bootstrap-complete && echo complete
```

### Recovering from a failed first boot

If the marker is still missing after about ten minutes, setup failed part-way. Do not repair the
instance by hand.

1. Read the log to find the failing step:

   ```bash
   ssh ubuntu@<static-ip> sudo tail -n 100 /var/log/cloud-init-output.log
   ```

2. Fix the first-boot script in `deedleague.yaml`.
3. Increment `InstanceGeneration` in `deedleague-params.json`, commit both changes, and run
   `infra/deploy.sh`. The instance is replaced (see below).

## Replacing the instance

The instance is replaced whenever `InstanceGeneration` is incremented, which you must do together
with any change to the first-boot script. CloudFormation creates the new instance, moves the
static IP to it and deletes the old one. The new instance has no environment file, no application
jar and a new SSH host key, so the app is down until you:

1. Remove the old host key from your own `known_hosts` (`ssh-keygen -R <static-ip>`), then confirm
   the first-boot completion marker `/var/lib/deedleague/bootstrap-complete` exists on the new
   instance (see *Checking the first boot*).
2. Run `infra/write-env.sh` against the new instance.
3. Update the instance's SSH host key wherever deployments verify it (the deployment pipeline's
   known-hosts entry):

   ```bash
   ssh-keyscan -t ed25519 <static-ip>
   ```

4. Trigger a deployment, which installs the jar and starts the service.

## Recovering from a failed first creation

If the very first creation of the stack fails and rolls back, the database `deedleague-db` is kept
(it is set to `Retain`), and its name blocks the next attempt. Because no stack has ever completed
creation, it cannot hold data.

1. Confirm the stack no longer exists. Delete it first if it is in `ROLLBACK_COMPLETE`:

   ```bash
   aws cloudformation describe-stacks --region eu-west-2 --stack-name deedleague
   aws cloudformation delete-stack --region eu-west-2 --stack-name deedleague   # only if ROLLBACK_COMPLETE
   ```

   `describe-stacks` must report that the stack does not exist.
2. Delete the leftover database without a final snapshot:

   ```bash
   aws lightsail delete-relational-database --region eu-west-2 --relational-database-name deedleague-db --skip-final-snapshot
   ```

3. Fix the cause and run `infra/deploy.sh` again.

Never use this procedure once the stack has been created successfully.

## Teardown and removing the retained database

Deleting the stack removes the instance and the static IP but keeps the database, because it is
set to `Retain`. Removing the database is always a separate, deliberate step:

1. Take a final snapshot and wait for it to become available:

   ```bash
   aws lightsail create-relational-database-snapshot --region eu-west-2 \
     --relational-database-name deedleague-db \
     --relational-database-snapshot-name deedleague-db-final-$(date -u +%Y%m%d)
   aws lightsail get-relational-database-snapshots --region eu-west-2
   ```

2. Once the snapshot shows as `available`, delete the database with the AWS CLI. Lightsail requires
   either a final-snapshot name or `--skip-final-snapshot`; step 1 already took the snapshot:

   ```bash
   aws lightsail delete-relational-database --region eu-west-2 --relational-database-name deedleague-db --skip-final-snapshot
   ```

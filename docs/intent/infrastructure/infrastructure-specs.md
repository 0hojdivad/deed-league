# Infrastructure — EARS Specs

Design: [infrastructure-design.md](infrastructure-design.md)

"The template" means the CloudFormation template `infra/deedleague.yaml`. "The app instance" means
the Lightsail instance that template declares. "The first-boot script" means the user-data script
the template supplies to the app instance.

## Stack resources

- [x] **INFRA-STACK-001**: The template shall declare exactly one `AWS::Lightsail::Instance`, one `AWS::Lightsail::StaticIp` and one `AWS::Lightsail::Database`, and no other resources.
- [x] **INFRA-STACK-002**: The template shall declare exactly four parameters: `InstanceGeneration`, `DomainName`, `AdminSshPublicKey` and `DeploySshPublicKey`.
- [x] **INFRA-STACK-003**: The template shall place both the app instance and the database in availability zone `eu-west-2a`.
- [x] **INFRA-STACK-004**: The template shall give the app instance bundle `small_3_0` and blueprint `ubuntu_24_04`.
- [x] **INFRA-STACK-005**: The template shall name the app instance `deedleague-app-` followed by the value of the `InstanceGeneration` parameter.
- [x] **INFRA-STACK-006**: The template shall enable the app instance's automatic snapshot add-on with a daily snapshot time of 01:00 UTC.
- [x] **INFRA-STACK-007**: The template shall declare a static IP named `deedleague-ip` attached to the app instance.
- [x] **INFRA-STACK-008**: The template shall give the database the name `deedleague-db`, bundle `micro_2_0` and blueprint `postgres_18`.
- [x] **INFRA-STACK-009**: The template shall set the database's master database name to `deedleague` and its master username to `deedleague`.
- [x] **INFRA-STACK-010**: The template shall disable public access to the database.
- [x] **INFRA-STACK-011**: The template shall enable the database's automated backups with a preferred backup window of 02:00–02:30 UTC.
- [x] **INFRA-STACK-012**: The template shall set the database's preferred maintenance window to Sundays 03:30–04:00 UTC.
- [x] **INFRA-STACK-013**: The template shall set both `DeletionPolicy` and `UpdateReplacePolicy` to `Retain` on the database.
- [x] **INFRA-STACK-014**: The template shall pass `aws cloudformation validate-template` in `eu-west-2`.
- [x] **INFRA-STACK-015**: The template shall declare the `DomainName` parameter with no default value and a minimum length of 1, so the stack cannot be created or updated without a domain.

## Network access

- [x] **INFRA-NET-001**: The template shall open TCP ports 22, 80 and 443 on the app instance to all IPv4 addresses (`0.0.0.0/0`) and all IPv6 addresses (`::/0`), and shall open no other ports.
- [x] **INFRA-NET-002**: When the app instance first boots, the first-boot script shall configure the SSH server to reject password authentication.
- [x] **INFRA-NET-003**: The `deedleague` systemd service installed by the first-boot script shall bind the application to `127.0.0.1` on port 8080 only.
- [x] **INFRA-NET-004**: When the app instance first boots, the first-boot script shall write a Caddy configuration that serves the `DomainName` parameter's value over HTTPS and reverse-proxies every request to `127.0.0.1:8080`.

## First-boot setup

- [x] **INFRA-BOOT-001**: When the app instance first boots, the first-boot script shall apply all pending Ubuntu package updates.
- [x] **INFRA-BOOT-002**: When the app instance first boots, the first-boot script shall enable Ubuntu unattended security upgrades.
- [x] **INFRA-BOOT-003**: When the app instance first boots, the first-boot script shall configure unattended upgrades to reboot the app instance automatically, when an upgrade requires a reboot, at 04:00 UTC.
- [x] **INFRA-BOOT-004**: When the app instance first boots, the first-boot script shall install the `openjdk-21-jre-headless` package from Ubuntu's repositories.
- [x] **INFRA-BOOT-005**: When the app instance first boots, the first-boot script shall install Caddy from Caddy's official package repository.
- [x] **INFRA-BOOT-006**: When the app instance first boots, the first-boot script shall create a system user `deedleague` with no login shell.
- [x] **INFRA-BOOT-007**: When the app instance first boots, the first-boot script shall create the directories `/opt/deedleague` and `/etc/deedleague`.
- [x] **INFRA-BOOT-008**: When the app instance first boots, the first-boot script shall install and enable a systemd service `deedleague` that runs `/opt/deedleague/app.jar` as the `deedleague` user, loads `/etc/deedleague/deedleague.env` as its environment, and restarts the application on failure.
- [x] **INFRA-BOOT-009**: While either `/opt/deedleague/app.jar` or `/etc/deedleague/deedleague.env` is missing on the app instance, the `deedleague` systemd service shall not start.
- [x] **INFRA-BOOT-010**: When the app instance first boots, the first-boot script shall create a user `deploy` whose only authorized SSH key is the `DeploySshPublicKey` parameter's value.
- [x] **INFRA-BOOT-011**: When the app instance first boots, the first-boot script shall install a sudoers rule allowing the `deploy` user to run, without a password, exactly `install -o root -g root -m 0644 /opt/deedleague/app.jar /opt/deedleague/app.previous.jar`, `install -o root -g root -m 0644 /home/deploy/app.jar /opt/deedleague/app.jar`, `install -o root -g root -m 0644 /opt/deedleague/app.previous.jar /opt/deedleague/app.jar` and `systemctl restart deedleague`, and no other command or argument list.
- [x] **INFRA-BOOT-012**: When the app instance first boots, the first-boot script shall authorize the `AdminSshPublicKey` parameter's value for the `ubuntu` user.
- [x] **INFRA-BOOT-013**: When every other first-boot step has succeeded, the first-boot script shall create the file `/var/lib/deedleague/bootstrap-complete` as its final action.
- [x] **INFRA-BOOT-014**: If any first-boot step fails, then the first-boot script shall stop immediately without creating `/var/lib/deedleague/bootstrap-complete`.
- [x] **INFRA-BOOT-015**: The first-boot script shall leave the app instance's system time zone set to UTC.
- [x] **INFRA-BOOT-016**: The first-boot script shall not reboot the app instance, even when the package updates it applies require a reboot.

## Secrets and the environment file

- [x] **INFRA-SEC-001**: The template shall contain no secret values: no passwords, OAuth client secrets or private keys.
- [x] **INFRA-SEC-002**: The template shall not set the database's master user password.
- [x] **INFRA-SEC-003**: When the operator runs `infra/write-env.sh`, the script shall read the database endpoint and the database master user password from the `deedleague-db` database with the AWS CLI.
- [x] **INFRA-SEC-004**: When the operator runs `infra/write-env.sh`, the script shall set `SPRING_DATASOURCE_URL` to `jdbc:postgresql://<endpoint>:5432/deedleague?sslmode=require`, where `<endpoint>` is the database endpoint address.
- [x] **INFRA-SEC-005**: When the operator runs `infra/write-env.sh`, the script shall set `SPRING_DATASOURCE_USERNAME` to `deedleague` and `SPRING_DATASOURCE_PASSWORD` to the database master user password.
- [x] **INFRA-SEC-006**: When the operator runs `infra/write-env.sh`, the script shall prompt the operator for the value of every variable listed in `.env.example` that the script does not derive from the stack.
- [x] **INFRA-SEC-007**: When `infra/write-env.sh` prompts for `FACEBOOK_CLIENT_SECRET`, the script shall not echo the typed value.
- [x] **INFRA-SEC-008**: When the operator runs `infra/write-env.sh`, the script shall write the assembled environment file to `/etc/deedleague/deedleague.env` on the app instance over SSH, owned by root with mode `0600`.
- [x] **INFRA-SEC-009**: When the operator runs `infra/write-env.sh`, the script shall not write the environment file, or any secret value, to the operator's local disk.
- [x] **INFRA-SEC-010**: When the operator runs `infra/write-env.sh`, the script shall not print any secret value to its output.
- [x] **INFRA-SEC-011**: The repository's `.env.example` shall list the name of every variable in the app instance's environment file, with no secret values.
- [x] **INFRA-SEC-012**: When `infra/write-env.sh` has written the environment file and `/opt/deedleague/app.jar` exists on the app instance, the script shall restart the `deedleague` systemd service.
- [x] **INFRA-SEC-013**: When the operator runs `infra/write-env.sh`, the script shall not read the existing environment file back from the app instance.
- [x] **INFRA-SEC-014**: The stack parameter file `infra/deedleague-params.json` shall contain no secret values.

## Changing the infrastructure

- [x] **INFRA-OPS-001**: When the operator runs `infra/deploy.sh`, the script shall create a CloudFormation change set for the stack `deedleague` in `eu-west-2` from `infra/deedleague.yaml` without executing it.
- [x] **INFRA-OPS-002**: When `infra/deploy.sh` has created a change set, the script shall display each resource change, marking every change that replaces a resource.
- [x] **INFRA-OPS-003**: When `infra/deploy.sh` has displayed a change set, the script shall execute it only after the operator explicitly confirms.
- [x] **INFRA-OPS-004**: If the operator declines a change set in `infra/deploy.sh`, then the script shall delete the change set and exit without changing the stack.
- [x] **INFRA-OPS-005**: If the change set created by `infra/deploy.sh` contains no changes, then the script shall report that and exit without prompting.
- [x] **INFRA-OPS-011**: When the operator runs `infra/deploy.sh`, the script shall take every stack parameter value from the committed file `infra/deedleague-params.json`.
- [x] **INFRA-OPS-006**: The infrastructure runbook `infra/README.md` shall describe the first creation of the stack, including pointing the Fasthosts `A` record at the static IP and running `infra/write-env.sh`.
- [x] **INFRA-OPS-007**: The infrastructure runbook `infra/README.md` shall describe the instance-replacement steps: confirm the first-boot completion marker, run `infra/write-env.sh`, update the SSH host key used by deployments, and trigger a deployment.
- [x] **INFRA-OPS-008**: The infrastructure runbook `infra/README.md` shall describe recovery from a failed first creation of the stack: confirm the stack no longer exists, then delete the leftover `deedleague-db` database without a final snapshot.
- [x] **INFRA-OPS-009**: The infrastructure runbook `infra/README.md` shall describe removing the retained database: take a final snapshot, then delete the database with the AWS CLI.
- [x] **INFRA-OPS-010**: The infrastructure runbook `infra/README.md` shall describe recovering from a failed first boot: read `/var/log/cloud-init-output.log`, fix the first-boot script, and replace the app instance by incrementing `InstanceGeneration`.

#!/usr/bin/env bash
# Writes the app instance's environment file, /etc/deedleague/deedleague.env.
#
# Run on the operator's machine after the stack is first created and after every instance
# replacement. The database values come from the deedleague-db database; every other variable
# listed in .env.example is prompted for, without echo. The assembled file is streamed over SSH
# straight into place: nothing is written to local disk and no secret value is printed.
#
# Needs: the AWS CLI with credentials for the account, and SSH access as ubuntu (the admin key).
#
# @spec INFRA-SEC-003, INFRA-SEC-004, INFRA-SEC-005, INFRA-SEC-006, INFRA-SEC-007, INFRA-SEC-008
# @spec INFRA-SEC-009, INFRA-SEC-010, INFRA-SEC-012, INFRA-SEC-013
set -euo pipefail

REGION=eu-west-2
DATABASE=deedleague-db
STATIC_IP=deedleague-ip
ENV_FILE=/etc/deedleague/deedleague.env

repo_root="$(cd "$(dirname "$0")/.." && pwd)"
example="$repo_root/.env.example"
if [ ! -f "$example" ]; then
  echo "write-env.sh: $example not found" >&2
  exit 1
fi

say() { printf '%s\n' "$*" >&2; }

say "Reading the database endpoint and password from $DATABASE ..."
endpoint="$(aws lightsail get-relational-database --region "$REGION" \
  --relational-database-name "$DATABASE" \
  --query 'relationalDatabase.masterEndpoint.address' --output text)"
db_password="$(aws lightsail get-relational-database-master-user-password --region "$REGION" \
  --relational-database-name "$DATABASE" --password-version CURRENT \
  --query 'masterUserPassword' --output text)"
host="$(aws lightsail get-static-ip --region "$REGION" \
  --static-ip-name "$STATIC_IP" --query 'staticIp.ipAddress' --output text)"

# Variable names from .env.example, in order (comments and blank lines skipped).
names=()
while IFS= read -r line; do
  line="${line%$'\r'}"
  case "$line" in
    '' | '#'*) continue ;;
  esac
  names+=("${line%%=*}")
done < "$example"

# Assemble the file in memory only.
content=""
for name in "${names[@]}"; do
  case "$name" in
    SPRING_DATASOURCE_URL) value="jdbc:postgresql://$endpoint:5432/deedleague?sslmode=require" ;;
    SPRING_DATASOURCE_USERNAME) value="deedleague" ;;
    SPRING_DATASOURCE_PASSWORD) value="$db_password" ;;
    *)
      # Every prompted value is read without echo; FACEBOOK_CLIENT_SECRET is among them.
      printf '%s: ' "$name" >&2
      IFS= read -r -s value || value=""
      printf '\n' >&2
      ;;
  esac
  content+="$name=$value"$'\n'
done

say "Writing $ENV_FILE on $host ..."
# The file goes over SSH's standard input, never through a local file. It is never read back.
printf '%s' "$content" | ssh -o StrictHostKeyChecking=accept-new "ubuntu@$host" \
  "sudo install -o root -g root -m 0600 /dev/stdin $ENV_FILE && if [ -f /opt/deedleague/app.jar ]; then sudo systemctl restart deedleague && echo 'Restarted deedleague.' >&2; fi"

say "Done. The environment file holds: ${names[*]}"

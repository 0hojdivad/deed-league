#!/usr/bin/env bash
# Deploys a built DeedLeague jar to the Lightsail instance: upload, keep the installed jar, install,
# restart, health-check, and roll back if the new jar never answers.
# Design: docs/intent/delivery/delivery-design.md
# @spec DLV-SCRIPT-001, DLV-SCRIPT-002, DLV-SCRIPT-003, DLV-SCRIPT-004, DLV-SCRIPT-005
# @spec DLV-SCRIPT-006, DLV-SCRIPT-007, DLV-SCRIPT-008, DLV-SCRIPT-009
#
# Settings, all from the environment:
#   JAR                 the jar to deploy
#   DEPLOY_HOST         the instance's address
#   APP_URL             the app's public address, such as https://deedleague.com
#   DEPLOY_SSH_KEY      the deploy key's private half
#   DEPLOY_KNOWN_HOSTS  the instance's host key line, as ssh-keyscan writes it
set -uo pipefail

CHECKS=24        # 2 minutes, checking every 5 seconds
INTERVAL=5
CURRENT=/opt/deedleague/app.jar
PREVIOUS=/opt/deedleague/app.previous.jar
UPLOADED=/home/deploy/app.jar

for name in JAR DEPLOY_HOST APP_URL DEPLOY_SSH_KEY DEPLOY_KNOWN_HOSTS; do
  if [ -z "${!name:-}" ]; then
    echo "deploy: $name is not set" >&2
    exit 2
  fi
done

secrets=$(mktemp -d)
cleanup() { rm -rf "$secrets"; }
trap cleanup EXIT
key="$secrets/key"
known_hosts="$secrets/known_hosts"
( umask 077; printf '%s\n' "$DEPLOY_SSH_KEY" > "$key"; printf '%s\n' "$DEPLOY_KNOWN_HOSTS" > "$known_hosts" )

# Only this key, only this host key, never a prompt, and no waiting for ever on a connection.
options=(-i "$key" -o IdentitiesOnly=yes -o StrictHostKeyChecking=yes -o "UserKnownHostsFile=$known_hosts"
         -o GlobalKnownHostsFile=/dev/null -o BatchMode=yes -o ConnectTimeout=30)
target="deploy@$DEPLOY_HOST"

remote() { ssh "${options[@]}" "$target" "$@"; }

fail() {
  echo "deploy: $1" >&2
  exit 1
}

# 1. Connect, which checks the host key, and see whether a jar is installed.
remote "true" || fail "could not connect to $target (is the host key in DEPLOY_KNOWN_HOSTS right?)"
had_jar=no
if remote "test -f $CURRENT"; then
  had_jar=yes
fi

# 2. Upload.
scp "${options[@]}" "$JAR" "$target:$UPLOADED" || fail "upload of $JAR failed"

# 3. Keep the installed jar.
if [ "$had_jar" = yes ]; then
  remote "sudo -n install -o root -g root -m 0644 $CURRENT $PREVIOUS" || fail "keeping the installed jar failed"
fi

# 4. Install and restart.
remote "sudo -n install -o root -g root -m 0644 $UPLOADED $CURRENT" || fail "installing the new jar failed"
remote "sudo -n systemctl restart deedleague" || fail "restarting the service failed"

# 5. Health check: up and answering means 401 from /api/me, with nobody signed in.
healthy() {
  local i code
  for (( i = 1; i <= CHECKS; i++ )); do
    code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 10 "$APP_URL/api/me")
    if [ "$code" = 401 ]; then
      return 0
    fi
    if (( i < CHECKS )); then
      sleep "$INTERVAL"
    fi
  done
  return 1
}

if healthy; then
  echo "deploy: deployed; $APP_URL is answering"
  exit 0
fi

# 6. Roll back.
if [ "$had_jar" = no ]; then
  fail "the app did not answer within 2 minutes, and there is nothing to roll back to"
fi
echo "deploy: the app did not answer within 2 minutes; rolling back to the previous jar" >&2
remote "sudo -n install -o root -g root -m 0644 $PREVIOUS $CURRENT" || fail "rolling back failed: the previous jar could not be put back"
remote "sudo -n systemctl restart deedleague" || fail "rolling back failed: the service could not be restarted"
if healthy; then
  fail "the new jar did not answer, so it was rolled back; the previous jar is healthy again"
fi
fail "the new jar did not answer, and the rollback did not bring the app back either"

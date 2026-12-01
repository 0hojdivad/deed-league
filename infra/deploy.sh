#!/usr/bin/env bash
# Applies infra/deedleague.yaml to the `deedleague` stack in eu-west-2 through a reviewed change set.
#
# Creates a change set (CREATE for a new stack, UPDATE otherwise) with the parameter values in the
# committed infra/deedleague-params.json, shows each resource change marking replacements, and
# executes it only when the operator types "yes". A declined change set is deleted; a change set
# with no changes is reported and removed without prompting.
#
# @spec INFRA-OPS-001, INFRA-OPS-002, INFRA-OPS-003, INFRA-OPS-004, INFRA-OPS-005, INFRA-OPS-011
set -euo pipefail

REGION=eu-west-2
STACK=deedleague

infra_dir="$(cd "$(dirname "$0")" && pwd)"
# The Windows AWS CLI needs Windows paths; cygpath exists only under Git Bash / Cygwin.
aws_path() { if command -v cygpath > /dev/null 2>&1; then cygpath -m "$1"; else printf '%s' "$1"; fi; }
template="file://$(aws_path "$infra_dir/deedleague.yaml")"
params="file://$(aws_path "$infra_dir/deedleague-params.json")"

# A stack that does not exist yet, or one left in REVIEW_IN_PROGRESS by a declined first
# creation, takes a CREATE change set.
if status="$(aws cloudformation describe-stacks --region "$REGION" --stack-name "$STACK" \
    --query 'Stacks[0].StackStatus' --output text 2>&1)"; then
  if [ "$status" = "REVIEW_IN_PROGRESS" ]; then type=CREATE; else type=UPDATE; fi
elif printf '%s' "$status" | grep -q 'does not exist'; then
  type=CREATE
else
  printf '%s\n' "$status" >&2
  exit 1
fi

change_set="deploy-$(date -u +%Y%m%d-%H%M%S)"
echo "Creating $type change set $change_set for stack $STACK in $REGION ..."
aws cloudformation create-change-set --region "$REGION" --stack-name "$STACK" \
  --change-set-name "$change_set" --change-set-type "$type" \
  --template-body "$template" --parameters "$params" \
  --query Id --output text > /dev/null

delete_change_set() {
  aws cloudformation delete-change-set --region "$REGION" --stack-name "$STACK" \
    --change-set-name "$change_set"
}

if ! aws cloudformation wait change-set-create-complete --region "$REGION" \
    --stack-name "$STACK" --change-set-name "$change_set" 2> /dev/null; then
  reason="$(aws cloudformation describe-change-set --region "$REGION" --stack-name "$STACK" \
    --change-set-name "$change_set" --query StatusReason --output text)"
  if printf '%s' "$reason" | grep -qiE "didn't contain changes|No updates are to be performed"; then
    echo "No changes: the stack already matches the template and parameters."
    delete_change_set
    exit 0
  fi
  echo "Change set failed: $reason" >&2
  exit 1
fi

echo
echo "Changes:"
aws cloudformation describe-change-set --region "$REGION" --stack-name "$STACK" \
  --change-set-name "$change_set" \
  --query 'Changes[].ResourceChange.[Action,LogicalResourceId,ResourceType,Replacement]' \
  --output text |
while IFS=$'\t' read -r action logical_id resource_type replacement; do
  replacement="${replacement%$'\r'}"
  case "$replacement" in
    True) mark="  <-- REPLACES the resource" ;;
    Conditional) mark="  <-- may REPLACE the resource" ;;
    *) mark="" ;;
  esac
  printf '  %-8s %-14s %-28s%s\n' "$action" "$logical_id" "$resource_type" "$mark"
done
echo

answer=""
read -r -p "Execute this change set? Type yes to apply: " answer || true
if [ "$answer" = "yes" ]; then
  aws cloudformation execute-change-set --region "$REGION" --stack-name "$STACK" \
    --change-set-name "$change_set"
  echo "Executing; waiting for the stack to finish ..."
  if [ "$type" = CREATE ]; then
    aws cloudformation wait stack-create-complete --region "$REGION" --stack-name "$STACK"
  else
    aws cloudformation wait stack-update-complete --region "$REGION" --stack-name "$STACK"
  fi
  echo "Stack $STACK is up to date."
else
  delete_change_set
  echo "Not applied: change set deleted, stack unchanged."
fi

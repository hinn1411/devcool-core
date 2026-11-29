#!/usr/bin/env bash
# What ElastiCache Serverless Valkey supports (P4-T05, ADR-0006): runs valkey-cli once in a
# throwaway Fargate task in the api SG, prints its log, deregisters the task definition.
# Needs an awake env and iam:PassRole on the api execution role.
#   usage: infra/scripts/valkey-probe.sh [env]   (default dev)
set -euo pipefail

environment="${1:-dev}"
name="devcool-$environment"
region="${AWS_REGION:-$(aws configure get region || echo us-east-1)}"
# Same digest as ValkeyTestContainer: this container gets the password.
image="valkey/valkey@sha256:9971099af41c36e887aabdfe22b80c0fe45df949163dfc9cb434febc57cfc3fc"
param() { aws ssm get-parameter --name "/devcool/$environment/$1" --query Parameter.Value --output text; }

host=$(param data/valkey_endpoint)
[ "$host" != "disabled" ] || { echo "Valkey is hibernated: run env-power resume first" >&2; exit 1; }
secret_arn=$(param data/valkey_api_secret_arn)
log_group=$(param data/log_group_api)
cluster=$(param app/cluster_name)
subnets=$(param app/api_subnet_ids)
security_groups=$(param app/api_security_group_ids)
execution_role=$(aws iam get-role --role-name "$name-api-execution" --query Role.Arn --output text)

# REDISCLI_AUTH (an ECS secret) keeps the password out of argv.
read -r -d '' probe <<'SH' || true
c="valkey-cli --tls -h $VALKEY_HOST -p 6379 --user devcool-api --no-auth-warning"
check() { echo "== $1"; }
sub_then_pub() { # <subscribe cmd> <channel or pattern> <publish cmd> <channel>
  timeout 4 $c $1 "$2" > /tmp/sub 2>&1 & sleep 1
  $c $3 "$4" hello; sleep 1; cat /tmp/sub; wait || true
}
check "PING";                           $c PING
check "default user (expect error)";    env -u REDISCLI_AUTH valkey-cli --tls -h "$VALKEY_HOST" -p 6379 PING 2>&1 || true
check "HELLO 3 (version, mode)";        $c HELLO 3
check "CLUSTER INFO";                   $c CLUSTER INFO 2>&1 | head -3
check "SET + GETDEL";                   $c SET probe:t 1 EX 30; $c GETDEL probe:t; $c GET probe:t
check "MSET across slots";              $c MSET probe:a 1 probe:b 2
check "MSET with a hash tag";           $c MSET "probe:{x}a" 1 "probe:{x}b" 2
check "20 SETs without -c (MOVED?)";    for i in $(seq 1 20); do $c SET "probe:k$i" 1 EX 30; done | sort | uniq -c
check "SUBSCRIBE + PUBLISH";            sub_then_pub SUBSCRIBE chat:ch:p1 PUBLISH chat:ch:p1
check "SSUBSCRIBE + SPUBLISH";          sub_then_pub SSUBSCRIBE chat:ch:p2 SPUBLISH chat:ch:p2
check "SUBSCRIBE + SPUBLISH (mixed)";   sub_then_pub SUBSCRIBE chat:ch:p3 SPUBLISH chat:ch:p3
check "PSUBSCRIBE + PUBLISH";           sub_then_pub PSUBSCRIBE 'chat:ch:*' PUBLISH chat:ch:p4
check "done"
SH

container_defs=$(jq -n --arg image "$image" --arg host "$host" --arg secret "$secret_arn" \
  --arg probe "$probe" --arg log_group "$log_group" --arg region "$region" '[{
    name: "probe", image: $image, essential: true,
    entryPoint: ["sh", "-c"], command: [$probe],
    environment: [{name: "VALKEY_HOST", value: $host}],
    secrets: [{name: "REDISCLI_AUTH", valueFrom: ($secret + ":password::")}],
    logConfiguration: {logDriver: "awslogs", options: {
      "awslogs-group": $log_group, "awslogs-region": $region, "awslogs-stream-prefix": "valkey-probe"}}
  }]')
task_def=$(aws ecs register-task-definition --family "$name-valkey-probe" --requires-compatibilities FARGATE \
  --network-mode awsvpc --cpu 256 --memory 512 --execution-role-arn "$execution_role" \
  --container-definitions "$container_defs" --query taskDefinition.taskDefinitionArn --output text)
trap 'aws ecs deregister-task-definition --task-definition "$task_def" >/dev/null' EXIT

run=$(aws ecs run-task --cluster "$cluster" --task-definition "$task_def" --launch-type FARGATE \
  --started-by valkey-probe \
  --network-configuration "awsvpcConfiguration={subnets=[$subnets],securityGroups=[$security_groups],assignPublicIp=DISABLED}")
task_arn=$(jq -r '.tasks[0].taskArn // empty' <<<"$run")
[ -n "$task_arn" ] || { echo "run-task placed no task: $(jq -c '.failures' <<<"$run")" >&2; exit 1; }
echo "Probe task: $task_arn"
aws ecs wait tasks-stopped --cluster "$cluster" --tasks "$task_arn"
# A task that never starts (e.g. secret access denied) has no log stream.
stopped=$(aws ecs describe-tasks --cluster "$cluster" --tasks "$task_arn" --query 'tasks[0].[stopCode,stoppedReason]' --output text)
[[ "$stopped" != TaskFailedToStart* ]] || { echo "Probe task failed to start: $stopped" >&2; exit 1; }
aws logs get-log-events --log-group-name "$log_group" \
  --log-stream-name "valkey-probe/probe/${task_arn##*/}" --start-from-head \
  --query 'events[].message' --output text | tr '\t' '\n'

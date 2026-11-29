# ElastiCache Serverless Valkey (ADR-0006) behind enable_valkey (ADR-0013). Hibernate destroys only
# the cache; the user, group and secret are free and stay.
# RBAC, one user per service. The password goes only into write-only args: never in state, and
# gha-plan refreshes the secret with ListSecretVersionIds, not GetSecretValue (bootstrap review #4).
locals {
  valkey_api_user_name = "devcool-api"
}

ephemeral "random_password" "valkey_api" {
  length  = 40
  special = false # AUTH and JSON need no escaping
}

# -@dangerous drops admin commands (FLUSHALL, KEYS, CONFIG, INFO, …).
resource "aws_elasticache_user" "api" {
  user_id              = "${local.name}-api"
  user_name            = local.valkey_api_user_name
  engine               = "valkey"
  access_string        = "on ~* &* +@all -@dangerous"
  passwords_wo         = ephemeral.random_password.valkey_api.result
  passwords_wo_version = var.valkey_api_password_version
}

# No default user needed: AWS turns it off for Valkey groups (ElastiCache RBAC docs).
resource "aws_elasticache_user_group" "valkey" {
  user_group_id = "${local.name}-valkey"
  engine        = "valkey"
  user_ids      = [aws_elasticache_user.api.user_id]
}

resource "aws_secretsmanager_secret" "valkey_api" {
  name        = "devcool/${var.environment}/valkey-api"
  description = "Valkey user for api tasks: {username, password}. Written by Terraform (write-only)."
}

# Changes only when the user is replaced (a new user gets this run's password), not on updates.
resource "terraform_data" "valkey_api_user_identity" {
  triggers_replace = [aws_elasticache_user.api.user_id, aws_elasticache_user.api.user_name, aws_elasticache_user.api.engine]
}

resource "aws_secretsmanager_secret_version" "valkey_api" {
  secret_id = aws_secretsmanager_secret.valkey_api.id
  secret_string_wo = jsonencode({
    username = local.valkey_api_user_name
    password = ephemeral.random_password.valkey_api.result
  })
  secret_string_wo_version = var.valkey_api_password_version

  lifecycle {
    replace_triggered_by = [terraform_data.valkey_api_user_identity]
  }
}

# No cache_usage_limits (minimums bill when idle) and no snapshots (temporary data).
resource "aws_elasticache_serverless_cache" "valkey" {
  count = var.enable_valkey ? 1 : 0

  name                     = "${local.name}-valkey"
  description              = "WS tickets, pub/sub, presence, rate limits (ADR-0006)"
  engine                   = "valkey"
  major_engine_version     = "8"
  subnet_ids               = split(",", data.aws_ssm_parameter.private_subnet_ids.insecure_value)
  security_group_ids       = [data.aws_ssm_parameter.sg_valkey_id.insecure_value]
  user_group_id            = aws_elasticache_user_group.valkey.user_group_id
  snapshot_retention_limit = 0
}

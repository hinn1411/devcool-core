variable "region" {
  description = "AWS region for the stack."
  type        = string
  default     = "us-east-1"
}

variable "environment" {
  description = "Environment name, used in resource names and SSM paths."
  type        = string
}

# The default lives here, not in the shared envs/<env>.tfvars: every stack reads that file,
# and the others would warn about an undeclared variable.
variable "media_bucket_name" {
  description = "Media bucket name. Matches the app's aws.s3.bucket default (application-ecs.properties)."
  type        = string
  default     = "devcool-media"
}

variable "aurora_engine_version" {
  description = "Aurora PostgreSQL version. Auto-pause at 0 ACU needs >= 16.3 (ADR-0009)."
  type        = string
  default     = "16.15"
}

# Defaults here, not in the shared tfvars (see media_bucket_name).
variable "enable_valkey" {
  description = "Create the Valkey cache. terraform-stack.sh sets false on hibernate (ADR-0013)."
  type        = bool
  default     = true
}

variable "valkey_api_password_version" {
  description = "Bump to rotate the devcool-api Valkey password (user and secret in one apply)."
  type        = number
  default     = 1
}

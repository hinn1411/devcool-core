-- P4-T10: when the user's last connection closed (after the 10 s offline grace).
-- Nullable: never seen since this release; expand only, nothing to contract.

alter table app_user add column if not exists last_seen_at timestamptz;

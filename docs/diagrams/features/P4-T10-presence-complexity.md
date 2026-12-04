# P4-T10 Presence: the complexity behind "online / offline"

> Blog material. Task: [P4-T10](../../plans/phases/phase-4-realtime-at-scale.md) · Brief: [briefs/P4-T10.md](../../journal/briefs/P4-T10.md) · Design: [03 §7](../../plans/architecture/03-chat-system-design.md)

**Verdict: high complexity.** The hardest task in Phase 4 so far. The code is small (4 Lua scripts, 1 adapter, 2 services, 1 controller, 1 migration); the difficulty is in design decisions that the phase file's one line ("online/offline with a 10 s grace") never mentions.

## Five hard problems that interact

| Problem | Why it's hard | How DevCool handles it |
|---|---|---|
| State shared across servers | N ECS tasks update the same user; no single server's memory can hold it | Valkey ZSET per user |
| Concurrency | Two tabs on two servers can both conclude "I'm the first connection" | Atomic Lua script, `{u}` hash tag, 20-thread IT |
| Time | Each server's clock is different, yet expiry must mean one thing | Valkey `TIME` inside the script |
| Partial failure | A server can crash mid-grace, or Valkey can be down | Fencing token, P4-T11 sweeper, presence degrades without failing connects |
| Fan-out cost | Pushes grow with members × online members | Push to channels ≤ 50 members, pull for the rest |

## Design decisions the phase file doesn't mention

1. **ZSET instead of key + Set.** A sweeper (P4-T11) can't find keys that have already expired, so expiry is stored as data (the score).
2. **Timer + fencing token for the grace period.** Close on node 1 → reopen on node 2 → close at +8 s: a plain timer on node 1 publishes offline 2 s after the real last close. A token checked with compare-and-delete makes stale timers do nothing.
3. **No keyspace notifications.** ElastiCache Serverless restricts `CONFIG`, and expiry events fire lazily, not at the TTL instant.
4. **`presence:due` written outside the script, only ever added to.** A script can't touch keys in two cluster slots. Staleness is safe: while a user has live connections, the earliest expiry only moves later, so a stale write can only make the sweeper look early.
5. **Connect and PING share one "touch" script.** A PING that arrives after the entry expired brings the user back online instead of failing silently.
6. **Removing an unknown connection is not "went offline".** Found in the refactor review: without it, a connect during a Valkey outage leads to an offline event that never had an online.
7. **Pull authorization.** `GET /presence?userIds=` returns co-members only; others are silently omitted (no 403 oracle). The phase file says nothing about this.
8. **The `chat:user:{id}` "removed" event.** Deferred to this task by an earlier note, but it's about membership, not presence, so it moved to P4-T16.

## Effort

- Prediction 4–5 h vs brief 9 h. Most of the gap is design work and race testing, not typing code.
- Risk sits in slices A (atomic Valkey core) and C (fenced offline). B and D follow existing codebase patterns.

## Why it's worth it

It's the classic interview question "how does online status work at scale?". Each row in the table is a likely follow-up: crashed nodes, flapping, push vs pull, clock skew, races. After this task, each answer is backed by code and a test.

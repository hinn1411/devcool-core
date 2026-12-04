# 0015 — Presence push per small channel on `chat:ch:{id}`, pull for the rest

- **Status:** Accepted (amends the presence part of 0006)
- **Date:** 2026-12-04
- **Phase:** P4

## Context
ADR-0006 routes "user-scoped events (presence, 'you were removed from channel')" over `chat:user:{userId}`, subscribed while that user has a local connection. That topic reaches **the user**, but presence of user X is for **X's co-members**, who are connected to other nodes. P4-T10 built the push differently:
- `PresenceService.pushToSmallChannels` (`application/service/presence/PresenceService.java:106`) publishes one `PresenceEvent(channelId, …)` per channel of X with ≤ 50 members (`PUSH_MAX_MEMBERS`, line 36; query `MemberRepository.findChannelIdsByUserIdWithAtMostMembers`).
- Events ride the existing per-channel backplane topics, and `DeliverToLocalConnectionsService.java:43` re-checks membership before `WsLocalEmitterAdapter.java:85` writes `PRESENCE`.
- Bigger channels pull `GET /api/v1/presence?userIds=` (1–20 ids, co-members only), as specified in 03 §7.

## Decision drivers
- No new subscription model on Serverless Valkey (no `PSUBSCRIBE`, ADR-0006 probe).
- Reuse the one delivery path that already enforces membership.
- A transition's publish count is bounded and independent of how many people watch.

## Options considered
| | Publishes per transition | Extra subscriptions | Authz at delivery | Notes |
|---|---|---|---|---|
| **A. Keep 0006: `chat:user:{X}`** | 1 | every node subscribes to each co-member's topic for each local connection | new code | Subscription churn on every join/leave; thousands of topics per node in big forums |
| **B. Push to each watcher's `chat:user:{Y}`** | O(co-members) | none new | new code | A 5,000-member forum → 5,000 publishes per flap |
| **C. Per small channel on `chat:ch:{id}` + pull** | O(small channels of X) | none | existing re-check | Chosen |
| **D. One global presence topic, resolve at delivery** | 1 | 1 | DB query per event per node | Every node receives every change; cost grows with total users, not with the audience |

## Decision
**C.** Presence of a user is published as one `PresenceEvent` per channel with ≤ 50 members on `chat:ch:{id}`; larger audiences pull. `chat:user:{id}` stays for events addressed to the user (e.g. "removed", P4-T16).

## Consequences
- Easier: no new topics or subscription bookkeeping; delivery authz and v1/v2 emitters are shared with chat events.
- Harder: a push reaches only connections that `SUBSCRIBE`d to that channel. The P5 client (P5-T04/T09) must subscribe to the DMs and small channels it shows presence for, or pull.
- Cost per transition = number of the user's small channels, uncapped today; per-user transition limits are in P4-T13.
- Accepted risk (03 §7): co-membership is self-granted, so anyone can watch a user's presence via a DM.

## Revisit when
- A user's small-channel count makes one transition exceed ~100 publishes (measure in the P4 load test), or
- P5 shows clients can't afford to `SUBSCRIBE` every presence-bearing channel: then move to B for DMs only.

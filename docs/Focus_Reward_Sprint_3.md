# Forewa (Focus Reward) — Sprint 3
## Reward Economy: Daily Accrual → Ledger → Spending

**Version:** 0.1  
**Date:** 2026-12-03  
**Sources:** BRD v0.4 (FR-050–059), Domain/Solution Spec v0.3 (§17, §24, §27.10), Implementation Plan v0.2 (Epic 4), Sprint 2 and development log through 2026-12-02.  
**Baseline:** Sprint 2 accepted by developer; last recorded clean Maven suite: 90 tests passed; Node: 5 passed. Real-service exit checks were developer-reported. Preserve existing behavior.

---

# 1. Sprint goal

A user can turn eligible confirmed focus into personal reward credit, correct previous earnings, and record spending without inconsistent accounting.

```text
FocusSession COMPLETED
        ↓
confirmed credited minutes + immutable eligibility/date snapshots
        ↓
RewardDailyAccrual (per user / start-local date)
        ↓
RewardTransaction (signed adjustment)
        ↓
Balance = SUM(ledger)
        ↓
record spending
```

XP and reward remain separate. Reward eligibility never changes XP. No real money is held, transferred, or paid by Forewa.

## Out of scope

Prerequisites, mastery, quests (including side quests and weekly selection), maintenance, templates, AI, cosmetics, and payment integrations. Reward Shop / Wishlist was previously discussed; the current Epic 4 and its authoritative reward API specify a ledger and manual spending, not a catalog. Do not silently drop the future shop or implement it as a new requirement in this sprint. Add it in a separately scoped slice after the accounting core is reliable.

# 2. Working agreement

Checkpoint-based, not day-based. Use the existing Maven project, Spring Security, JPA, Flyway, PostgreSQL and Testcontainers. Do not recreate the app shell or replace the Sprint 2 timer.

Per the mentoring agreement (dev log, 2026-11-25): the assistant may implement entities/domain types, supporting migrations and meaningful tests; the developer leads services, controllers, security and frontend unless explicitly delegated. First reason through service transaction boundaries before implementation. Checkpoints are acceptance gates, not requests to generate every class in advance.

Before starting, run `mvn clean test` and the existing Node tests. Record the baseline. Verify the actual migration sequence and repository signatures; no source repository was inspected in preparing this document.

# 3. Accounting rules

All money uses integer euro cents; no floating-point arithmetic for amounts.

For user U and immutable reward date D:

```text
eligibleMinutes(U,D) = SUM(credited_minutes)
  WHERE user_id = U
    AND reward_local_date = D
    AND reward_eligible_snapshot = true
    AND status = COMPLETED

earnedCents(U,D) = min(floor(eligibleMinutes / 20) * 100, 500)

delta = targetEarnedCents - previousEarnedCents
balanceCents(U) = SUM(all signed reward_transaction.amount_cents)
```

Avoid overflow in formula by bounding the number of earned blocks before multiplying. SUM results and balance use `long`; no rows means zero. `eligible_minutes` may exceed 100; only money is capped. Persist exact eligible minutes, not capped minutes.

| Eligible minutes | Earned cents |
|---:|---:|
| 0 | 0 |
| 19 | 0 |
| 20 | 100 |
| 39 | 100 |
| 40 | 200 |
| 59 | 200 |
| 60 | 300 |
| 79 | 300 |
| 80 | 400 |
| 99 | 400 |
| 100 | 500 |
| 101 | 500 |

12 credited minutes + 8 credited minutes on the same reward day = €1. Use the existing per-session `floor(confirmed_seconds / 60)`; do not aggregate leftover seconds into additional credited minutes. Ineligible completed sessions still count for XP but not reward. ACTIVE, REVIEW_REQUIRED and DISCARDED earn zero reward.

The full session is assigned to its start-local date even if finished after midnight. Later timezone changes do not move existing sessions. No midnight job is required. Today is determined from the user's current configured IANA timezone; historical earning dates are determined from snapshots.

## Explicit sprint design decisions (review before implementation)

**D3-01 — Correction after spending (accepted by developer, 2026-12-04).** Permit a signed negative balance caused by correction only, block every new spend until sufficient credit returns, and display the deficit clearly. Never clamp the balance, silently erase spending, or refuse a legitimate duration correction. Example: earn €5, spend €5, correct eligible time from 100 to 60 minutes → balance −€2, new spends forbidden. Future earnings offset the deficit. Spending and deficit display remain later checkpoints.

**D3-02 — Existing Sprint 2 data (accepted by developer, 2026-12-04).** Backfill earnings for all historical eligible completed sessions using their existing snapshots, including archived skills. Do not infer eligibility from current skill settings. Use a repeat-safe reconciliation path, no new XP and no duplicate adjustments. Checkpoint 5 implements and verifies this before it is run on real data.

**D3-03 — Serialization.** Use a single per-user reward serialization point for all earning adjustments, corrections, backfill and spending, in addition to the already-existing owner-scoped focus row lock. Proposed implementation strategy is in Checkpoint 4; exact repository methods are developer-led. Do not rely on only the daily accrual lock for a balance spanning all days.

# 4. Domain model and database

## Class diagram (domain entities)

```mermaid
classDiagram
direction LR
class UserAccount {
  UUID id
  String timezone
}
class SkillNode {
  UUID id
  boolean rewardEligible
}
class FocusSession {
  UUID id
  FocusSessionStatus status
  int creditedMinutes
  boolean rewardEligibleSnapshot
  LocalDate rewardLocalDate
  String timezoneSnapshot
}
class RewardDailyAccrual {
  UUID id
  LocalDate localDate
  int eligibleMinutes
  int earnedCents
  Instant updatedAt
  long version
}
class RewardTransaction {
  UUID id
  RewardTransactionType type
  int amountCents
  LocalDate localDate
  String description
  Instant createdAt
}
class RewardTransactionType {
  <<enumeration>>
  FOCUS_EARNING_ADJUSTMENT
  SPEND
}
UserAccount "1" -- "0..*" FocusSession
SkillNode "1" -- "0..*" FocusSession
UserAccount "1" -- "0..*" RewardDailyAccrual
UserAccount "1" -- "0..*" RewardTransaction
RewardTransaction --> RewardTransactionType
```

Daily accrual is an accounting projection keyed by user/date, not a new focus source of truth. Transactions link to the user and, for earnings, local date; no required FK from an individual transaction to a session (one adjustment can reflect several sessions).

## ER diagram (reward slice)

```mermaid
erDiagram
    USER_ACCOUNT ||--o{ REWARD_DAILY_ACCRUAL : owns
    USER_ACCOUNT ||--o{ REWARD_TRANSACTION : owns
    USER_ACCOUNT ||--o{ FOCUS_SESSION : owns
    SKILL_NODE ||--o{ FOCUS_SESSION : trained
    REWARD_DAILY_ACCRUAL {
        uuid id PK
        uuid user_id FK
        date local_date
        int eligible_minutes
        int earned_cents
        timestamptz updated_at
        bigint version
    }
    REWARD_TRANSACTION {
        uuid id PK
        uuid user_id FK
        varchar type
        int amount_cents
        date local_date
        varchar description
        timestamptz created_at
    }
    FOCUS_SESSION {
        uuid id PK
        uuid user_id FK
        uuid skill_id FK
        varchar status
        int credited_minutes
        boolean reward_eligible_snapshot
        date reward_local_date
        varchar timezone_snapshot
    }
    USER_ACCOUNT {
        uuid id PK
        varchar timezone
    }
    SKILL_NODE {
        uuid id PK
        boolean reward_eligible
    }
```

Existing tables are shown partially. The pair `(user_id, local_date)` is unique on `reward_daily_accrual`, not on `reward_transaction`.

# 5. Checkpoint 1 — Reward persistence and schema

**Goal:** the database can represent both accrued earnings and an immutable signed ledger.

Use the next available Flyway version (likely V5 after V4 focus; inspect actual files first). Never rewrite a migration already applied to a persistent database.

### RewardDailyAccrual

- `id` UUID PK; `user_id` required FK; `local_date` required DATE.
- `eligible_minutes` required integer, nonnegative; `earned_cents` required integer, 0..500.
- `updated_at` required TIMESTAMPTZ; `version` required BIGINT / `@Version`.
- `UNIQUE(user_id, local_date)` with a named constraint.

### RewardTransaction

- `id` UUID PK; `user_id` required FK; `type` required enum mapped as string.
- `amount_cents` required signed integer, nonzero.
- `local_date` nullable in general, required for `FOCUS_EARNING_ADJUSTMENT`.
- `description` varchar(240), required and nonblank for `SPEND`.
- `created_at` required TIMESTAMPTZ.
- `SPEND` amount must be negative; earnings adjustments may be positive or negative. Spend date may remain null (not an earned-day adjustment).
- Append only: no update/delete API or business service method that rewrites ledger entries. Account deletion is a later privacy feature, not a ledger correction.

Use DB CHECK constraints for valid type, amount and applicable required fields; validate descriptions at the service/API boundary too. Index ledger by `(user_id, created_at)` (stable ID tie-breaker in queries), and verify the existing focus `(user_id, reward_local_date)` index. Do not add a mutable balance to UserAccount.

### Tests / done

PostgreSQL/Testcontainers: migration + Hibernate validation; duplicate user/date accrual rejected; two dates/users allowed; invalid earned amounts rejected; required fields and signed transaction types enforced; positive/negative adjustments and negative spend persist. Existing Sprint 1/2 tests still pass. Repositories need owner-scoped day lookup, ledger history and signed SUM; use actual project naming.

# 6. Checkpoint 2 — RewardCalculator (pure)

**Goal:** implement the formula once, independently of HTTP/JPA.

Input: nonnegative eligible credited minutes. Output: earned cents (0..500) and, if needed, minutes to the next euro. Keep daily-cap handling consistent. At/above cap the next reward is unavailable (null in API). At 0/20/40/etc. below cap, next reward needs 20 minutes, not zero.

Tests: every boundary in §3; larger input; negative input rejected; 12+8; 99→100; 100→101; minutes-to-next at 0, 19, 20, 99, 100; no integer overflow. Done: unit tests pass without Spring context.

# 7. Checkpoint 3 — Per-skill eligibility and snapshots

**Goal:** users choose what earns reward, without rewriting history.

Inspect the existing skill DTOs, PATCH and UI before adding new fields. Expose `rewardEligible` for TRAINABLE skills using the existing skill endpoint; preserve the existing default. CATEGORY is not directly reward-eligible; reject attempts to enable it (or follow the existing documented validation convention). PATCH omitted means unchanged; explicit false must work; reject invalid null according to the existing contract. Changing eligibility changes only future sessions. Current running and historical sessions keep the snapshots from Start Focus.

Tests: enable/disable, omission, owner isolation, category rejection, start before toggle then finish afterward, start after toggle; both sessions still earn normal XP. UI switch is added in Checkpoint 8.

# 8. Checkpoint 4 — Daily recalculation and atomicity

**Goal:** one committed focus change produces exactly its accounting effect.

Existing Sprint 2 finish/review/PATCH paths already lock the session and derive XP. Extend those transactions, not the controller and not a detached asynchronous reward update.

Conceptual algorithm (not a prescribed Java implementation):

```text
begin transaction
  acquire owner-scoped focus row lock (existing lifecycle operations)
  validate transition / duration / ownership
  if changing a COMPLETED credit or transitioning to COMPLETED:
      acquire shared per-user reward lock BEFORE changing focus credit
      persist focus change and flush before aggregate query
      lock/find-or-create accrual for snapshot date
      recompute eligible completed minutes from committed + own writes
      target = calculator(eligibleMinutes)
      delta = target - previous earnedCents (zero for new accrual)
      update accrual minutes and earnedCents
      if delta != 0: append signed FOCUS_EARNING_ADJUSTMENT
commit together
```

For a noneligible session, no reward changes are necessary; XP is still updated by the normal lifecycle. For note-only PATCH, no reward adjustment is needed. A duration change within the same reward bracket updates minutes even when delta is zero. REVIEW_REQUIRED/discarded sessions get no credit. Repeated finish of an already COMPLETED session returns the existing result and never appends another transaction.

### Concurrency design

- Default PostgreSQL READ COMMITTED is sufficient with the shared lock; acquire it before reading/calculating any reward aggregate or balance. A read under an earlier transaction snapshot is not sufficient.
- Proposed lock order for focus mutations: focus row → user reward serialization point → accrual row. Spending and backfill take the reward serialization point and never take a focus write lock afterward. Keep this order consistent; inspect existing Start/GET normalization paths and account locking for potential inversions before choosing the concrete lock. Use an account row lock or equivalent shared transaction-scoped lock; no JVM-only synchronized block.
- Lock the same reward serialization point for all users' individual reward mutations, not a global lock. A unique accrual constraint is still a backstop against duplicate first-day creation.
- Avoid catching integrity violations and continuing in an aborted transaction. Do not use REQUIRES_NEW to commit rewards separately from focus. A failed reward write rolls back the focus credit too.
- If a summary combines several DB queries, obtain a coherent committed view (single statement or read transaction with appropriate snapshot); never return a half-updated ledger/day.

### Tests

- Finish 12 and 8 minutes on one date → 20/100 and one +100 entry.
- Same bracket correction updates minutes but no ledger entry; upward correction crosses a bracket; downward correction crosses a bracket.
- 100+ minutes caps earnings; correction below cap reduces earnings; correcting while above cap produces no delta.
- Normal finish, stale review resolution, completed-duration PATCH, duplicate finish, zero duration, discard and ineligible flows.
- Two dates are independent; date/timezone and eligibility snapshots remain immutable; cross-midnight session uses its start date.
- Concurrent different completed sessions on same date do not lose an adjustment; concurrent corrections on distinct sessions recalculate exact totals; concurrent corrections on different dates are safe against spends (Checkpoint 6).
- Force ledger persistence failure: focus completion/correction and accrual change both roll back. Assert stored totals and rows, not just response status.

Done: for each user/day, daily accrual equals recomputation from eligible focus, and the sum of earning adjustments for that date equals accrued cents. No partial credit.

# 9. Checkpoint 5 — Historical reconciliation

**Goal:** introduce rewards into a database already containing completed sessions without requiring users to delete history.

Implement D3-02 after confirming the policy. Provide a one-time operator-controlled, restart-safe initialization (migration or maintenance command appropriate to the existing project; no public endpoint). Group historical eligible completed sessions by `(user_id, reward_local_date)`; reuse the accounting formula and delta semantics. If using a SQL data migration, verify it produces the same result as the runtime calculator and is safely applied before new writes. If using application reconciliation, serialize per user and never run competing unguarded initialization jobs. Do not run backfill after switching on writes unless it shares the same lock.

Tests: empty database, existing historical sessions, noneligible and discarded excluded, different users/dates, multiple sessions on same date, no duplicates on rerun, already-reconciled day, correction after backfill, XP unchanged. Document rollout and actual chosen method. Done: old and new eligible sessions obey one consistent accounting policy.

# 10. Checkpoint 6 — Spend operation

**Goal:** record a personal purchase using existing credit without overdraft.

```text
POST /api/v1/rewards/spends
```

Proposed request (integer cents):

```json
{"amountCents": 250, "description": "Book"}
```

Require positive integer amount within supported integer range, nonblank trimmed description ≤240 chars. Never accept userId, signed amount, balance or transaction type from client.

Transaction: authenticate → acquire same per-user reward lock → calculate signed ledger sum → reject if balance < amount → append SPEND with negative amount → commit and return recorded transaction and/or updated balance. No mutable balance column. Insufficient balance: `409 INSUFFICIENT_REWARD_BALANCE`. Invalid input: `400 VALIDATION_FAILED` (existing error format). Keep DB details private.

Spending itself cannot cause a negative balance. If D3-01 accepted, a negative balance from an earning correction blocks spending; later earnings restore it. This is accounting, not real debt or a demand for payment.

Duplicate requests for spending are not inherently idempotent like focus completion: two distinct purchases may have identical descriptions and amounts. Disable repeat submit while pending; do not automatically retry an ambiguous POST. A client-generated idempotency key is a possible separate refinement if retries are required; do not deduplicate by description/amount.

Tests: earn and spend exact balance; spend partial; zero/negative/overflow invalid; description validation; insufficient funds no row; concurrent spends against same balance exactly one succeeds when only one is affordable; concurrent correction vs spend serializes correctly (spend first may lead to correction-induced deficit, correction first may reject spend); different users unaffected; unauthenticated rejected. If D3-01 accepted, verify deficit and recovery explicitly. Done: no successful spend takes its pre-spend balance below zero.

# 11. Checkpoint 7 — Reward read APIs and error contract

```text
GET /api/v1/rewards
GET /api/v1/rewards/transactions
POST /api/v1/rewards/spends
```

Proposed response for current day (actual names can follow existing project DTO style):

```json
{
  "balanceCents": 350,
  "localDate": "2026-12-03",
  "eligibleMinutesToday": 47,
  "earnedCentsToday": 200,
  "dailyCapCents": 500,
  "minutesToNextReward": 13
}
```

`balanceCents` includes all dates and all spends; `earnedCentsToday` is the reward from today's eligible minutes, unaffected by spending. Return zeros for absent accrual/ledger, no synthetic write just to read a day. At daily cap use null for minutes to next reward. History is owner-scoped, ordered by createdAt descending with stable ID tie-breaker, with bounded/paginated results. Show signed amount, type, earning date (if present), description and createdAt. No user-supplied owner ID. Use current valid user timezone to choose today; a timezone change does not rewrite old dates.

Tests: empty state; correct summary after finish/spend/correction; cap; date rollover with controlled Clock; timezone change; historical signed entries; ordering/paging; cross-user isolation; standard 401/403/400/409 ProblemDetail. Follow current stable error naming; no new competing contract.

# 12. Checkpoint 8 — Existing UI integration

**Goal:** end-to-end reward loop in Forewa's existing dark UI.

- Skill detail: eligibility switch for TRAINABLE skills with explanation that XP is independent.
- Existing overview: reward balance, today earned / €5, eligible minutes, minutes to next euro (or daily cap reached).
- Finish/review/correction: refresh reward totals after successful operation, distinguish XP from reward delta; display a negative adjustment when it occurs. Do not confuse the daily earned total with the newly earned delta. Reuse existing post-save/refresh-failure handling.
- Reward history: entries for positive earning, negative correction, spend; display local earning date separately from transaction timestamp.
- Spend dialog: amount in euros converted exactly to integer cents (validate decimal string, max two fractional digits, no float rounding), description, confirm, show insufficient balance. If correction-induced deficit allowed, show negative balance and block spend until affordable.
- Explain: credit is personal bookkeeping, not stored money; no checkout, payment or withdrawal.

Existing timer, graph, review and correction controls must continue to work. Use normal UI, not only Postman. Add Node coverage for amount parsing, disabled pending state, successful mutation followed by refresh failure, reward delta/deficit display, and HTML escaping. Real browser walkthrough must use real backend, not just mocked API.

# 13. Checkpoint 9 — Integration review and sprint exit

Run `mvn clean test`, existing Node tests and new reward UI tests. Do not compare only test counts: verify actual assertions and no skipped critical scenarios. Test real PostgreSQL, not H2 for locking/partial-index behavior. Use fixed Clock or test fixtures for day boundaries; no production test-only endpoints.

### Normal-UI exit scenario (fresh test account / controlled test date)

All figures below are incremental from a zero balance, except where specified. Record actual observed values.

| Step | Action | Expected |
|---|---|---|
| 1 | Eligible TRAINABLE skill with ACTIVE goal | Enable reward; XP still independent |
| 2 | Finish 12 min | XP 12; eligible 12; earned/balance €0 |
| 3 | Finish 8 min same date | XP 20; eligible 20; earned/balance €1 |
| 4 | Finish another 80 min | XP 100; earned/balance €5; cap reached |
| 5 | Finish 20 min ineligible skill | XP 120; eligible stays 100; balance €5 |
| 6 | Record spend €2 | balance €3; today's earned still €5 |
| 7 | Correct 80-minute session to 40 | XP 80; eligible 60; earned €3; adjustment −€2; balance €1 |
| 8 | Attempt €2 spend | 409; no new transaction |
| 9 | Spend €1 | balance €0 |
| 10 | Correct 40-minute session to 20 | XP 60; eligible 40; earned €2; adjustment −€1; balance −€1 if D3-01 accepted |
| 11 | Finish 20 eligible min | XP 80; eligible 60; earned €3; balance €0 |
| 12 | Finish 20 more eligible min | XP 100; eligible 80; earned €4; balance €1 |
| 13 | Reload / sign out / sign in | same ledger, totals, balance and history |
| 14 | Second user | independent rewards; no other user's history/spend access |

Additional automated gates: exact thresholds and cap; cross-midnight/date snapshots; stale review completion; duplicate finish; concurrent starts remain safe; concurrent earnings/corrections and spending; backfill repeat safety; rollback on reward write failure. For boundary scenarios use isolated test fixtures, not manual production DB edits. Record if any manual step is not independently verified.

### Ledger reconciliation check

For each user and date:

```text
eligible_minutes == SUM(eligible COMPLETED credited_minutes for date)
earned_cents == calculator(eligible_minutes)
SUM(FOCUS_EARNING_ADJUSTMENT amounts for date) == earned_cents
balance == SUM(all signed transactions for user)
```

Missing accrual for a zero-eligible date is equivalent to zero. A legitimate negative balance must match recorded ledger entries, never a hidden repair.

### Definition of done

- Real UI earn/correct/spend loop works, after reload/relogin.
- Historical policy and correction-after-spend policy are recorded and tested.
- Focus and rewards commit atomically; XP remains derived.
- Concurrent mutations preserve ledger and daily totals; spending cannot overdraw.
- Owner isolation, immutable snapshots, stable errors and complete test suite verified.
- No new feature from Epic 5 introduced.

# 14. Learning and implementation order

```text
1. persistence / constraints
2. pure calculator
3. skill eligibility
4. transactional recalculation (core)
5. historical reconciliation
6. spend and concurrency
7. read APIs
8. UI
9. exit gate
```

Core learning targets: why a ledger is different from an XP projection; why `delta` rather than cumulative daily award is inserted; how a per-user lock protects both daily rows and global balance; JPA flush vs commit and visibility of the aggregate; why reward and focus must share a transaction; why history and mutable eligibility must be separated; how tests prove a race rather than merely run two requests.

Suggested first developer-led reasoning task (after schema/calculator): explain what happens when two sessions on different dates finish concurrently with a spend request. Identify the shared resource and where its lock must be acquired, before writing the reward service.

# 15. Immediate task

Start with Checkpoint 1 only: inspect existing V4 and migration sequence; add `RewardDailyAccrual`, `RewardTransaction`, `RewardTransactionType`, constraints and PostgreSQL persistence tests. Then implement the pure calculator. Review D3-01 and D3-02 before integrating any reward writes or backfilling the existing database.

Sprint 1 and Sprint 2 documents remain unchanged. After Sprint 3, the next planned epic is prerequisites, optional mastery and quests; exact sprint split is to be determined after this gate.

## Reward rollout and historical reconciliation

Historical reconciliation is an operator-invoked command, not an HTTP endpoint and not an automatic startup job. It uses each session's saved eligibility/date, takes the same per-user lock as live reward writes, and commits one user at a time. Running it again recalculates the same targets and does not append duplicate adjustments. A restart after a failure can safely resume by rerunning it.

For an existing database, stop the normal application, build the executable jar, and run the command from the project directory with the usual database and OAuth configuration available. Flyway applies V5 before reconciliation. Only after the command completes successfully should the normal reward-enabled application be started:

```bash
mvn -DskipTests package
java -Dloader.main=org.rostyslav.forewa.reward.RewardReconciliationCommand \
  -cp target/Forewa-0.0.1-SNAPSHOT.jar \
  org.springframework.boot.loader.launch.PropertiesLauncher --server.port=0
```

The command temporarily starts the normal application context on an ephemeral port, reconciles, then closes it. It has been exercised against a disposable PostgreSQL database; the developer's persistent database has not been reconciled by the assistant. The normal-UI exit scenario in §13 still requires a real-service walkthrough before declaring Sprint 3 passed.

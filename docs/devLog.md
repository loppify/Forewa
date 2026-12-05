# Development Log — Focus Reward

This log records the developer's work and learning for career reflection. It distinguishes implemented work from verified behavior and open follow-ups. Existing code or tests are not attributed to the developer unless their authorship is known.

## Learning and implementation history

### Path ownership and API testing — implemented; broader suite needs cleanup

- Implemented user-scoped path detail lookups using both the requested path ID and the authenticated user's ID.
- Wrote MockMvc tests for path creation, listing, updating, archiving, and user isolation.
- Practiced the full HTTP test flow: OIDC-authenticated test requests, CSRF tokens on state-changing requests, response assertions, and extracting JSON responses.
- Learned to verify persisted ownership by following the resource-to-owner relationship rather than comparing unrelated IDs.
- Existing `Checkpoint1Test` was not authored by the developer; it is not claimed as their work.

### Skill-tree API and domain rules — in progress

- Implemented the `SkillNode` persistence model, category/trainable types, request/response DTOs, repository queries, and controller/service routes for creating, listing, reading, modifying, and archiving skills.
- Added owner-scoped path/skill lookups and parent validation for same-path membership and the `CATEGORY`/`TRAINABLE` rule.
- Learned how Spring Data derived-query names traverse nested entity properties, including the skill → path → user ownership chain.
- Added optional `sortOrder` handling and learned that the service must choose an order when the request omits it; the current defaulting behavior still merits review for gaps and root-node ordering.
- Changed the response parent field to a nullable parent UUID rather than serializing a `SkillNode` entity, avoiding nested persistence data and account-field exposure.

### Hierarchy-cycle validation — targeted test verified

- Implemented an ancestor-walk check when reparenting a skill: start at the proposed parent and follow parent links toward the root; reject the move if the moved node is encountered.
- Added a test that persists a valid three-node chain and attempts to move its root under a descendant.
- Verified the indirect-cycle scenario in the focused test and again in the full clean suite.
- Learned that a cycle test should build a valid persisted tree and exercise a move that would create a cycle, rather than relying on unsaved circular JPA objects.

### Error handling and optional PATCH fields — concepts reviewed

- Learned the checked/unchecked exception distinction and why application domain exceptions commonly extend `RuntimeException` and are translated centrally by `@RestControllerAdvice`.
- Reviewed how to choose API outcomes for validation errors, missing resources, authorization failures, and state conflicts using `ProblemDetail`.
- Worked through PATCH semantics: omitted fields should remain unchanged; request DTOs need nullable fields for optional input, with validation applied only to supplied values. This remains a follow-up for the path PATCH endpoint, which still uses the create request type.

### Mockito agent and test-runner diagnostics — in progress

- Added Mockito as a Java agent for Maven Surefire after encountering JDK dynamic-agent warnings.
- POM review found Surefire's `@{argLine}` placeholder had no project property; the developer added an empty `<argLine/>` property, allowing the standard test JVM to start.
- Test output shows Maven is running on JDK 27 even though `java.version` targets Java 21. Align the Maven runtime with JDK 21 (or deliberately configure a supported toolchain) when addressing JDK-specific warnings.

### Goal creation slice — in progress — 2026-11-16

- Added the initial `SkillGoal` entity, create request/response DTOs, repository, service/controller endpoint, and `V3__skill_goal.sql` migration.
- Learned to compare JPA entity mappings and Flyway column definitions using Hibernate's `ddl-auto=validate` rather than letting Hibernate alter the schema.
- Corrected the numeric and date migration types to match the `BigDecimal` and `LocalDate` entity mappings, and retained the partial unique index for one active goal per skill rather than an unconditional unique constraint.
- Updated goal creation to associate an owner-scoped skill, reject category skills, permit planned goals alongside an active goal, initialize the active start time, validate enum presence, and return a conflict for an existing active goal.
- Added goal listing, activation, achievement, replacement, abandonment, and content-modification operations. Updated transitions to reject reactivating closed goals, made replacement close the active goal, and made PATCH text constraints permit omitted values while rejecting blank supplied text.
- Owner-scoped goal listing and specific invalid-transition handling are now implemented. Error-contract follow-ups: route category-goal rejection through the specific not-trainable exception, map unexpected validation failures consistently, and avoid exposing raw database details in the active-goal constraint response. Checkpoint 4 remains in progress.
- Added `Checkpoint4Test` coverage for multiple planned goals, active-goal creation/activation, sequential conflict, and concurrent activation. Latest review found missing assertions and lifecycle/ownership test cases; no tests were run during that review.
- Encountered a concurrent active-goal insert/update rejected by PostgreSQL's `one_active_goal_per_skill_constraint`. This confirms the database invariant is acting as the final concurrency guard; translate only this named constraint violation to the existing `ACTIVE_GOAL_ALREADY_EXISTS` 409 response. Follow-up remains open.

## Verification history — 2026-11-15

- An earlier non-clean test run discovered a stale compiled `Checkpoint2Test` after its source was renamed. Its old cleanup code caused foreign-key errors; the current `Checkpoint2And3Test.clean()` deletes skills before paths.
- Latest `mvn clean test`: **21 tests run, 0 failures, 0 errors**. The clean build removed stale test bytecode left by renaming the test class, and null-safe parent-ID response mapping fixed the root-skill NPE.
- Checkpoint 3 is **in progress**, not complete. Remaining test coverage includes GET/list and individual skill reads, ordinary PATCH behavior, archive persistence, self-parent rejection, and tree persistence after reload/restart.

## Current verification — 2026-11-16

- Latest `mvn test` — 2026-11-16: **21 tests run, 0 failures, 0 errors** after the goal-model/migration updates.
- There are still no goal-specific tests in the test suite, so the goal creation endpoint and its domain rules are not yet verified. The new goal-creation slice remains **in progress**.

## Latest test diagnosis — 2026-11-19

- The developer reported `Checkpoint4Test.testTransitionsViolation` failing on a second direct repository save with `ObjectOptimisticLockingFailureException`.
- Diagnosis: `SkillGoal` has `@Version`; the first save increments the persisted version. The test then reuses an older detached instance instead of the version returned by `save` or reloaded from the repository. The next save is rejected as stale.
- Updated the test to keep the entity returned from each save when manually seeding terminal statuses, so the next update carries the latest `@Version`. This avoids reusing the stale detached instance; rerun is still needed to verify.
- Test-design follow-up: prefer creating terminal states through lifecycle operations, or seed matching lifecycle timestamps when direct persistence setup is intentional.
- The developer chose to defer these test refinements and stronger concurrent-conflict assertions until the end of the sprint. Keep them as deferred follow-ups; focus on the current checkpoint work first.

## Error-contract review — 2026-11-20

- Reviewed `GlobalExceptionHandler` against Sprint 1 Checkpoint 5 without running tests.
- Existing handlers provide `ProblemDetail` responses for several path, skill, and goal domain errors. Follow-ups: align `SKILL_IS_NOT_TRAINABLE` and `NodeTypeViolation` mappings with the documented codes/statuses; add a stable validation-error response; keep database constraint details out of client responses; and configure authentication/authorization failures in Spring Security's filter chain.
- The Sprint document requires `RESOURCE_NOT_FOUND`, while current resource handlers emit resource-specific codes. Confirm whether those specific codes are acceptable additions or whether the contract should use the generic code.

## API security errors — in progress — 2026-11-22

- Added `ApiAuthenticationEntryPoint` and `ApiAccessDeniedHandler` in `SecurityConfig`, returning ProblemDetail bodies with `AUTH_REQUIRED` (401) and `FORBIDDEN` (403). These are user-authored additions following assistant examples; no successful request-level verification is recorded yet.
- 2026-11-23: Wired an ordered `/api/**` security filter chain to both handlers, leaving the existing Google OIDC chain for other requests. An early focused run confirmed API 401/`AUTH_REQUIRED` while an older test still expected a redirect; that test was later updated. The developer reports real Google login works. CSRF response-body coverage remains a separate follow-up.

## Sprint 1 Checkpoint 6 — UI implementation by assistant — 2026-11-23

- At the developer's explicit request, the assistant built a desktop-first, phone-usable Spring-served HTML/CSS/JavaScript UI. The visual language is modern and anime-inspired through panels, color, and subtle geometry, without characters or character artwork. These UI files are assistant-authored, not claimed as the developer's own coding work.
- The interface covers Google sign-in, account timezone confirmation/editing and sign-out, path creation/list/detail, nested category/trainable skill trees, and current/planned/historical goals with creation, editing, activation, achievement, replacement, and abandonment.
- The assistant allowed public access to the landing page and static assets in the browser security chain, kept the API chain authenticated, and disabled API saved requests so anonymous page initialization does not redirect login back to JSON.
- Verification: `node --check src/main/resources/static/app.js` passed; `mvn -Dtest=FrontendAccessTest test` passed (2 tests), confirming public UI assets and API 401/403 ProblemDetail responses. Early assertion/contract test failures were corrected. On 2026-11-23 the developer reports completing a manual visual UI walkthrough and confirming real Google login works; this is user-reported verification, not assistant-run browser testing.

## Alternate skill graph — assistant implementation — 2026-11-23

- At the developer's request, the assistant retained the nested skill tree and added an optional Obsidian-like graph view with connected category/trainable nodes. The Graph view switch lives in the existing account/settings panel and is stored in browser localStorage separately for each account; no backend preference or domain state changes were made.
- The graph uses canvas to draw hierarchy links and labels and supports click-to-open, node dragging, background panning, wheel/button zoom, fit-to-view, responsive sizing, and a keyboard-accessible skill list. Moving a visual node does not change its saved parent relationship.
- Verification: `node --test src/test/js/skill-graph.test.cjs` passed (node selection, drag without navigation, cleanup), JavaScript syntax checks passed for `app.js` and `skill-graph.js`, and `mvn -Dtest=FrontendAccessTest test` passed (2 tests, including public access to the graph script). The developer reports the manual graph/UI visual walkthrough passed on 2026-11-23.

## Current checkpoint verification — 2026-11-23

- The developer reports Google login and the manual UI/graph visual walkthrough work. The assistant independently ran `mvn clean test`: **31 tests, 0 failures, 0 errors, 0 skipped**. This verifies the automated suite, not the full nine-part manual Sprint 1 exit test.
- Next gate: confirm the full Sprint 1 exit scenario in the normal UI, especially blocked child-under-trainable behavior, goal history after relogin/restart, and direct cross-user ID access. Then do Checkpoint 7 cleanup/review; do not mark the sprint complete solely from a green build or visual walkthrough.
- Follow-up report from the developer: the relogin/persistence and second-user ownership checks asked about in review are good. This is user-reported manual verification; the remaining Checkpoint 7 code cleanup/review has not yet been performed.

## Checkpoint 7 review — 2026-11-23

- Developer reported the preceding UI and ownership/persistence walkthroughs working and made a small goal-test expectation update to align category-goal errors with 409. Assistant review inspected Sprint 1 entity/service/security/error boundaries against the newer BRD v0.4 and Domain Spec v0.3 (which leave Sprint 1 scope unchanged).
- `mvn clean test` independently verified again: **31 tests, 0 failures, 0 errors, 0 skipped**. This does not cover all archive/patch edge cases.
- Review findings at that point: goal PATCH permitted changing closed-goal content (historical criterion integrity); skill PATCH permitted blank names; archiving a category with active descendants could detach them from the visible tree; request-validation errors used `INVALID_REQUEST` rather than the documented `VALIDATION_FAILED` code. These were review guidance, not completed fixes at the time.

## Checkpoint 7 follow-up — 2026-11-23

- The developer changed skill PATCH validation to allow an omitted name while rejecting supplied blank names, changed the skill archive API route to `/api/v1/skills/{skillId}/archive`, and mapped bean-validation failures to `VALIDATION_FAILED`. The developer chose to reject archiving categories with active children; this archive rule is a design decision, not implemented yet.
- Independent `mvn clean test`: **31 tests, 0 failures, 0 errors, 0 skipped**. These tests do not verify category-archive rejection or the frontend archive action.
- Follow-ups: implement the category-archive guard and its HTTP/domain error, update the assistant-authored frontend archive request to the renamed API route (currently still posts to `/api/v1/skills/{id}`), and verify both. Historical goal editing remains an unresolved policy question from review. Checkpoint 7 remains in progress.

## Skill archive consistency — assistant fix — 2026-11-23

- At the developer's explicit request, the assistant added a guard to reject archiving a category with unarchived direct children, returning `409 INVALID_SKILL_HIERARCHY` with an actionable message. A leaf can still be archived, and a category can be archived after its children are archived. This avoids leaving active children orphaned in the tree.
- The assistant updated the UI archive action to call the documented `/api/v1/skills/{skillId}/archive` endpoint and added a PostgreSQL-backed MockMvc test of both rejection and the successful child-then-parent archive sequence. These changes are assistant-authored.
- Verification: `mvn -Dtest=SkillArchiveTest test` passed (1 test), `node --check src/main/resources/static/app.js` passed, and `git diff --check` passed. The full suite has not been rerun since these changes. Historical goal-editing policy from Checkpoint 7 remains an open review question.

## Post-archive verification — 2026-11-24

- Assistant ran `mvn clean test` after the archive guard, UI route fix, and integration test: **32 tests, 0 failures, 0 errors, 0 skipped**. The prior note about not having rerun the full suite is now superseded.
- Category-archive behavior is covered by a focused PostgreSQL-backed test, but the updated frontend archive button has not been manually rechecked since the URL change. Selected Sprint 1 manual checks are user-reported; completion of the exact nine-part exit test has not been explicitly confirmed. Historical closed-goal editing remains a product-policy decision before declaring Checkpoint 7 fully resolved.

## Closed-goal history decision — 2026-11-24

- The developer decided that `ACHIEVED`, `REPLACED`, and `ABANDONED` goals are read-only. This preserves the recorded success criterion and other historical content after a goal closes.
- Implementation remains open: reject PATCH on closed goals in the goal service before applying fields, return the existing invalid-goal-transition conflict response, and verify that rejected edits leave the saved goal unchanged. `PLANNED` and `ACTIVE` goals remain editable.

## Closed-goal read-only implementation — assistant fix — 2026-11-24

- Following the developer's decision and request to carry the work forward, the assistant added a pre-mutation guard in `GoalService.modifySkillGoal`. PATCH now rejects `ACHIEVED`, `REPLACED`, and `ABANDONED` goals with `409 INVALID_GOAL_TRANSITION`; `PLANNED` and `ACTIVE` remain editable. This implementation and its test are assistant-authored.
- Added a PostgreSQL-backed MockMvc test covering both editable states and all three closed states, including checks that rejected updates leave title, criterion, and status unchanged.
- Verification: focused test passed (1 test); subsequent `mvn clean test` passed **33 tests, 0 failures, 0 errors, 0 skipped**. The previous note that implementation remained open is superseded.

## Mentoring agreement update — 2026-11-25

- The developer delegated future JPA entity/domain-type work, supporting Flyway migrations, and meaningful test implementation to the assistant. Services, controllers, security, and frontend remain developer-led unless explicitly delegated for a task.
- The project Teacher agent instructions were updated accordingly, including links to the current BRD v0.4, Domain Spec v0.3, and Implementation Plan v0.2. This records a workflow preference, not a completed application feature.

## Sprint 2 Checkpoint 1 — focus persistence and JPA review — 2026-11-25

- The developer supplied the `FocusSession` JPA entity, status enum, and V4 Flyway migration with a named PostgreSQL partial unique index for one ACTIVE session per user. The assistant reviewed these against Sprint 2 Checkpoint 1; this does not attribute the assistant's tests to the developer.
- The assistant authored `FocusSessionPersistenceTest` using PostgreSQL/Testcontainers and JPA/SQL checks: migration and Hibernate schema validation, an ACTIVE session round-trip with snapshots/version, rejection of a second ACTIVE for the same user, independent ACTIVE sessions for different users, and coexistence of REVIEW_REQUIRED with ACTIVE.
- Verification: focused tests **4 passed**; `mvn clean test` **37 passed, 0 failures, 0 errors, 0 skipped**. The tests establish the named active-session database backstop, not service-level start behavior.
- Checkpoint 1 remains **in progress**: `FocusSessionRepository` has not been added. Review also found that `status` is nullable in the entity and migration (so null bypasses the ACTIVE index), required audit/version DB columns are nullable, and snapshot/ownership fields lack an explicit immutable-update mapping. These are follow-ups, not verified fixes.

## Sprint 2 JPA hardening — assistant fix — 2026-11-25

- At the developer's explicit request, the assistant made `FocusSession.status` required, aligned both `@ManyToOne` mappings with non-optional ownership, and marked user/skill links plus start-time and reward snapshots as non-updatable in JPA. Lifecycle status and confirmed duration remain mutable.
- Initially prepared a forward-only V5 as a precaution against changing an applied V4. The developer later confirmed V4 had not been applied to a persistent database, so the constraints were merged into V4 and the unused V5 was removed.
- Extended the assistant-authored PostgreSQL persistence tests to verify the migration and required columns, and to reload a session after attempted snapshot reassignment while allowing a valid status change. Focused test run before the merge: **5 passed**; full `mvn clean test`: **38 passed, 0 failures, 0 errors, 0 skipped**.
- The developer elected to create `FocusSessionRepository` when needed; it remains absent, and Sprint 2 Checkpoint 1 should not be called complete by the formal checklist yet. The JPA/migration defects from the earlier review are resolved for fresh test databases; updating a pre-existing local database has not been independently checked.

## Sprint 2 migration consolidation — 2026-11-25

- The developer confirmed V4 had not been applied to a persistent database and asked to combine V4 and V5. The assistant made `status`, `created_at`, `updated_at`, and `version` required directly in V4, removed the unapplied V5, and updated the migration test. The partial unique ACTIVE-per-user index remains unchanged.
- Verification: `mvn clean test` after consolidation passed **38 tests, 0 failures, 0 errors, 0 skipped** with a fresh PostgreSQL Testcontainer. This does not verify an existing local database; the developer's V4-unapplied confirmation governs the migration choice.

## Sprint 2 snapshot semantics — 2026-11-26

- Clarified that a focus session stores the user's timezone, the start date in that timezone, and the skill's reward eligibility as they were at session start. Persistence tests that supply these values do not verify that the Start Focus service computes them.
- The focused test run did not reach execution: the in-progress service called `setRewardLocalDate()` without its required `LocalDate` argument. Service derivation remains unverified.
- Follow-up review: the developer added the timezone-to-local-date conversion. `mvn -Dtest=FocusSessionPersistenceTest test` now passes all 5 tests, including the updated midnight-boundary persistence fixture. These tests do not call Start Focus. Checkpoint 2 remains in progress: route mapping, required session fields, eligibility snapshot, and stale-session/conflict handling still need work.
- Second review, 2026-11-26: the developer corrected the route and request validation, populated the required session fields, copied skill reward eligibility, and added the ten-hour check. The five persistence tests passed again. Start Focus still needs an atomic stale-session update and insert, elapsed time based on `startedAt`, review timestamps/duration, timezone validation, and consistent duplicate-start error handling. The endpoint itself was not exercised.

## Sprint 2 Start Focus review — 2026-11-27

- The developer put stale-session normalization and session creation in one service transaction, switched elapsed time to `startedAt`, and began recording `stoppedAt`. Review found that raw elapsed seconds are still hardcoded to the ten-hour threshold, and timezone validation, note persistence, and uniform duplicate-start errors remain open.
- `mvn -Dtest=FocusSessionPersistenceTest test`: **5 passed**. This verifies persistence and the database index, not the Start Focus endpoint or concurrent request behavior.
- Follow-up: the developer now stores actual elapsed seconds and the request note, queries by the session owner, and uses `FOCUS_ALREADY_ACTIVE` in both service pre-checks. The five persistence tests passed again. Remaining review findings: null or unrecognized timezone handling, missing active-goal error wiring, and mapping PostgreSQL's named focus-session constraint to the same conflict response. No endpoint or concurrency behavior was verified in this run.

## Sprint 2 Start Focus fixes — 2026-11-27

- At the developer's request, the assistant fixed timezone validation, wired the missing-active-goal conflict, and mapped the named PostgreSQL focus-session uniqueness violation to the existing `409 FOCUS_ALREADY_ACTIVE` response.
- Added regression coverage for invalid timezones, missing active goals, stale-session rollover, sequential duplicate starts, and translation of a real duplicate JPA insert. `mvn clean test`: **42 passed, 0 failures, 0 errors, 0 skipped**. Concurrent HTTP starts were not exercised in this run.

## Sprint 2 Checkpoint 3 — test design — 2026-11-27

- Reviewed the current-session requirements and focus code. Existing tests cover stale rollover through Start Focus, not through GET; the current-session GET route was not found in the inspected source.
- Identified the next tests: repeated GET preserves session identity and start time, a fixed clock makes the exact ten-hour boundary deterministic, and an over-ten-hour GET persists review status without awarding XP or blocking the next start. No new tests were written or run in this review.
- Clarified that “goal summary” is a small display DTO for the current timer, not the full goal entity. The spec does not define its exact fields; suggested starting with the active goal's ID and title, and adding the success criterion only if the timer displays it.
- Follow-up, 2026-11-29: `GET /api/v1/focus-sessions/current` is now present. Ran the existing `FocusSessionPersistenceTest`: **9 passed**. The run verified the existing persistence and Start Focus scenarios, but did not exercise GET. Open coverage: fresh starts, category/archived/foreign skills, simultaneous starts, and GET refresh and time-boundary behavior. No test source was changed during this review.

## Sprint 2 Checkpoints 2 and 3 — API verification — 2026-11-29

- The developer implemented the Start Focus and Current Session flows, with previously logged assistant fixes. At the developer's request, the assistant added PostgreSQL-backed MockMvc tests for successful starts, timezone and reward snapshots, skill and goal guards, ownership, and simultaneous starts. The race test lets both requests pass the service checks before inserting: PostgreSQL rejects one insert, the API returns `409 FOCUS_ALREADY_ACTIVE` without exposing the constraint name, and one active session survives.
- Added repeated current-session reads and deterministic ten-hour boundary checks. Exactly ten hours stays `ACTIVE`; one second later, GET persists `REVIEW_REQUIRED` with the elapsed duration and stop time, awards no credit, and frees the slot for a new start.
- Verification: `mvn clean test` passed **51 tests, 0 failures, 0 errors, 0 skipped**, including 18 focus-session tests. This verifies the backend behavior, not browser refresh or relogin. No application code changed in this test pass.

## Sprint 2 Checkpoint 4 — write-lock guidance — 2026-11-30

- The developer asked how to load a focus session with a write lock. The assistant explained how an owner-scoped Spring Data JPA lookup with `PESSIMISTIC_WRITE` lets the finish transaction check status after acquiring the lock, so a duplicate finish can return the existing result instead of crediting twice. Guidance only; no application changes or tests run.

## Sprint 2 through Checkpoint 5 — assistant review — 2026-12-01

- Reviewed the developer's in-progress Finish endpoint and the earlier focus flows against the Sprint 2 checkpoint requirements. The owner-scoped pessimistic write lookup is present, but stale finishes are overwritten as COMPLETED, normal finishes omit duration/correction/note fields, zero seconds is rejected, and the endpoint returns no result. Existing REVIEW_REQUIRED finishes return silently; review and discard endpoints are not implemented.
- Current-session GET reports an active-goal error when no active session exists and assumes the skill still has an active goal. Concurrent normalization with Finish is not covered; GET uses a detached entity and has no shared row-lock transaction.
- Verification: `mvn -Dtest=FocusSessionPersistenceTest test` passed **18 tests**. These tests cover persistence, start and current-session happy/boundary paths, but do not exercise Finish, review, discard, or transition concurrency. No application changes made in this review.

## Sprint 2 lifecycle fixes — assistant implementation — 2026-12-01

- At the developer's request, the assistant implemented the reviewed backend work through Checkpoint 5: locked, owner-scoped finish/review/discard transitions; persisted duration and correction details; inclusive duration validation; idempotent finish responses; and stable focus errors. Over-ten-hour finishes now remain REVIEW_REQUIRED without credit.
- Current-session GET returns 204 when empty and tolerates a closed active goal; stale normalization now uses the same row-lock strategy as lifecycle transitions. A review session does not block a new start. The response exposes session credit; derived skill/character progression and UI workflows are later sprint work.
- Added PostgreSQL-backed MockMvc tests for duration boundaries, review and discard, ownership, idempotency, and concurrent finish and stale-read transitions. `mvn clean test` passed **69 tests, 0 failures, 0 errors, 0 skipped**. Browser workflows were not verified.

## Sprint 2 Checkpoint 6 — assistant implementation — 2026-12-01

- At the developer's request to continue, the assistant added owner-scoped, row-locked PATCH for completed sessions. Supplied durations are validated and recalculate credited minutes; omitted fields stay unchanged, explicit null clears notes, and explicit null duration is rejected. Unsupported fields are rejected, and other session states cannot be patched.
- Added PostgreSQL-backed MockMvc coverage for note edits, duration increases/decreases/zero, invalid or forbidden fields, non-completed states, ownership, and immutable snapshots. `mvn clean test` passed **72 tests, 0 failures, 0 errors, 0 skipped**. Derived progression APIs and browser workflows remain later sprint work.

## Sprint 2 Checkpoint 7 — assistant implementation — 2026-12-01

- At the developer's request to continue, the assistant added owner-scoped character, skill/category, and path XP endpoints. Totals are derived from completed sessions' credited minutes, including archived skills' historical credit; category aggregation traverses descendants without adding XP to the character total. No XP balances were introduced.
- PostgreSQL-backed MockMvc tests cover status filtering, nested category aggregation, corrections, archived skills, empty totals, authentication and cross-user isolation. `mvn clean test` passed **74 tests, 0 failures, 0 errors, 0 skipped**. Character level calculation and UI remain later checkpoints.

## Sprint 2 Checkpoint 8 — assistant implementation — 2026-12-01

- At the developer's request to continue, the assistant added the pure character-level calculator using the documented exponential thresholds. Character progression now includes level, thresholds, XP within the current level, XP remaining, and percentage, while retaining lifetime XP. At level 100, the next threshold is null, remaining/within-level XP are zero, and progress is 100%.
- Tests check all documented fixed thresholds, both sides of every level boundary, progress arithmetic, invalid inputs, the maximum-level cap and XP above it, plus the authenticated progression API. `mvn clean test` passed **87 tests, 0 failures, 0 errors, 0 skipped**. The Sprint 2 UI workflow remains to be implemented and verified.

## Sprint 2 Checkpoint 9 — assistant implementation — 2026-12-01

- At the developer's request to continue in the existing visual style, the assistant extended the existing dark card-based UI with Start Focus, a persistent running timer, Finish/Discard, review of stale sessions, completion/progress details, and recent completed-session correction. The overview shows character level, XP and progress; skill detail shows focused minutes and XP. Existing navigation, palette and modal patterns were retained.
- Added owner-scoped endpoints for unresolved review sessions and the 20 most recent completed sessions so review and correction remain available after reload. PostgreSQL-backed MockMvc tests verify ownership and persisted list contents; Node tests cover focus surface rendering/escaping, review refresh ordering and duration validation.
- Verification: `mvn clean test` **89 passed, 0 failures, 0 errors, 0 skipped**; `node --test src/test/js/focus-ui.test.cjs src/test/js/skill-graph.test.cjs` **4 passed**; `node --check src/main/resources/static/app.js` passed. No browser visual walkthrough or full normal-UI sprint exit test was performed; these remain open.

## Sprint 2 Checkpoint 10 — assistant cleanup — 2026-12-01

- Reviewed focus error mappings, owner-scoped lookups, row-locked transitions, derived XP and snapshot/PATCH rules against the checkpoint. The assistant fixed the focus UI's post-save flow so a failed refresh does not leave a successful review appearing unsaved; duplicate-start conflicts now refresh the displayed active timer.
- Added an HTTP assertion for discarded-session error codes, a concurrent correction test, and a JavaScript regression test for successful review followed by refresh failure. `mvn clean test` passed **90 tests, 0 failures, 0 errors, 0 skipped**; the two Node test files passed **5 tests**; `node --check src/main/resources/static/app.js` passed.
- Automated verification does not complete the sprint exit gate: the full normal-UI walkthrough, including browser/relogin persistence, second-tab behavior, correction and stale-session recovery, still needs a real browser run.

## Sprint 2 exit-gate progress — assistant browser check — 2026-12-01

- Reviewed the Sprint 2 exit scenario and ran a headless Chromium walkthrough of the served UI using an isolated simulated API. It exercised starting a timer, reload persistence, finishing with 5 minutes, correcting to 3 minutes, reviewing a stale session for 90 minutes while another session is active, and discarding the active session. The simulated service held all test data in memory and did not write to the developer's account.
- The browser check passed and no application code changed. It verifies UI interactions against simulated responses, not Google login, actual server persistence or a live second-tab race. The prior PostgreSQL/MockMvc suite covers corresponding backend scenarios separately. The complete real-user normal-UI exit walkthrough remains open; do not mark Sprint 2 passed on this check alone.

## Sprint 2 real-service exit confirmation — 2026-12-02

- The developer confirmed the requested real-service checks passed: sign-out/sign-in persistence of history, XP and level; second-tab active-session protection; a five-to-three-minute correction reflected in XP; stale-session recovery while allowing another start; and second-user session/XP isolation. This is developer-reported verification, not an assistant-run real-browser test.
- Combined with the previously recorded PostgreSQL concurrency/XP tests and simulated-API browser walkthrough, the developer accepted the Sprint 2 exit gate. The precise 14-step script was not individually reported line by line. The implementation plan's next epic is Epic 4, Reward Economy; no Sprint 3 document has been created yet.

## Sprint 3 Checkpoint 1 — assistant persistence implementation — 2026-12-03

- The developer requested the start of Sprint 3. The assistant followed the already-present `Focus_Reward_Sprint_3.md` plan and preserved it. Pre-change baseline: `mvn clean test` **90 passed**, existing Node tests **5 passed**.
- The assistant added forward-only V5 reward persistence: per-user/date accruals with versioning and named uniqueness/range constraints; signed earning adjustments and negative spends with required fields/type checks; owner-scoped accrual/history/balance queries; and a ledger entity without update/delete repository methods. No reward service, API, automatic earnings or backfill was introduced.
- PostgreSQL/Testcontainers tests verify Flyway/Hibernate validation, accrual uniqueness/ranges/versioning, transaction signs and required fields, signed user-isolated totals, and bounded history ordering including identical timestamp tie-breaking. Post-change `mvn clean test`: **95 tests, 0 failures, 0 errors, 0 skipped**. V5 was tested against fresh containers; it has not been applied to the developer's persistent database by this work.
- Next: the pure calculator in Checkpoint 2. The proposed correction-after-spending and historical-backfill policies (D3-01/D3-02) remain decisions to confirm before integrating reward writes or backfilling existing sessions.

## Sprint 3 Checkpoint 2 — assistant calculator implementation — 2026-12-03

- At the developer's request to continue, the assistant added a pure `RewardCalculator`. It derives integer cents from nonnegative credited minutes, caps earnings at 500 cents, and reports minutes to the next euro or null at the cap. The calculation bounds earned blocks before multiplication and accepts long inputs without overflow.
- `mvn -Dtest=RewardCalculatorTest test` passed **17 tests, 0 failures, 0 errors, 0 skipped**, covering every documented boundary, next-reward values, 12+8 minutes, the cap, negative inputs and `Long.MAX_VALUE`. The full suite was not rerun for this isolated calculator change; the preceding Checkpoint 1 clean suite passed 95 tests.
- This calculator is not yet connected to focus or the ledger. D3-01 and D3-02 remain open before reward writes or historical reconciliation.

## Sprint 3 Checkpoint 3 — assistant eligibility implementation — 2026-12-04

- At the developer's request to continue, the assistant exposed `rewardEligible` in skill create, PATCH, detail and list responses. The existing false default is preserved; omitted PATCH values remain unchanged, explicit false works, explicit null is rejected, and enabling a category returns the existing node-type error. Requests remain owner-scoped. The assistant updated the DTOs and service; the planned UI switch belongs to Checkpoint 8.
- PostgreSQL-backed MockMvc coverage verifies creation/defaults, category and cross-user rejection, PATCH omission/false/null behavior, and start-time snapshots across eligibility toggles. Two completed sessions retain their respective eligibility snapshots and both contribute normal XP. An initial run exposed record deserialization treating an omitted field like null; setter-based request binding resolved it.
- Verification: focused focus-session suite **47 passed**; `mvn clean test` **115 tests, 0 failures, 0 errors, 0 skipped**. This verifies snapshots and XP, not reward accrual, which remains a later checkpoint. D3-01/D3-02 remain unresolved before integrating reward writes or backfilling history.

## Sprint 3 Checkpoint 4 — assistant accrual implementation — 2026-12-04

- The developer accepted D3-01: an honest correction can produce a negative signed balance; spending must later be blocked until credit recovers. The developer accepted D3-02: include all historical eligible completed sessions using their saved date/eligibility snapshots, including archived skills. The Sprint 3 plan records both decisions; spending controls and historical reconciliation are still later checkpoints.
- At the developer's request to continue, the assistant connected eligible focus finish, review completion and duration corrections to same-transaction daily accrual and signed ledger deltas. Lock order is focus row → user account row → accrual; the aggregate runs after flushing the focus change. Duplicate finish, ineligible sessions, discard and note-only edits do not add ledger entries. No backfill has been run.
- PostgreSQL/MockMvc tests cover accumulated 12+8 minutes, threshold and cap corrections, signed deficits after an existing spend, date/user isolation, unchanged XP, stale review, discarded and ineligible sessions, barrier-synchronized simultaneous completions/corrections, and rollback of focus/accrual on real ledger constraint failures. Focused suite before the final test addition: **54 passed**; final `mvn clean test`: **123 tests, 0 failures, 0 errors, 0 skipped**.
- Checkpoint 5 remains necessary before a real rollout: reconcile historical eligible sessions using the same user lock and delta calculation. The assistant has not applied the migration, reward writes or backfill to the developer's persistent database. Spend enforcement, coherent read APIs and UI remain later checkpoints.

## Sprint 3 Checkpoints 5–9 — assistant implementation — 2026-12-05

- At the developer's request to continue through the sprint, the assistant added restart-safe, operator-invoked historical reconciliation using the same per-user lock and daily delta logic. It includes archived skills and saved snapshots. Added serialized spend, coherent reward summary and bounded owner-scoped ledger history APIs, plus validation and `INSUFFICIENT_REWARD_BALANCE` handling. No automatic production backfill was run.
- Extended the existing UI style with trainable-skill eligibility controls, reward balance/daily progress, signed/paged history, spending, deficit display and reward deltas for focus completion/correction. Spend amounts use exact decimal-string-to-cents conversion and an ambiguous network failure is not automatically retried.
- Added PostgreSQL-backed coverage for repeat reconciliation, archived skills, separate users/dates, exact reward loop, validation, negative balance and recovery, simultaneous spends and correction/spend races. Added a fixed-clock timezone boundary test and Node coverage for cent parsing, escaping, deficits, pending submit and ambiguous spend failures. `mvn clean test` **130 tests, 0 failures, 0 errors, 0 skipped**; all **9 Node tests passed**; JavaScript syntax and `git diff --check` passed.
- `mvn -DskipTests package` passed. The packaged reconciliation command was executed successfully against a separate disposable PostgreSQL container, which was stopped afterward; the command and rollout order are documented in the Sprint 3 plan. It has not been run against the developer's persistent database.
- Sprint 3 is **not yet declared passed**: the plan requires the full earn/correct/spend UI scenario with the real backend and relogin. That real-service walkthrough has not been performed by the assistant. Reconcile historical data before enabling the reward-enabled application on the existing database.

## Sprint 3 real-service exit confirmation — 2026-12-05

- The developer confirmed that historical reconciliation was run on the existing database and that the real-service earn → correct → spend UI walkthrough, reload/sign-in persistence and second-user isolation checks passed. This is developer-reported verification; the assistant did not independently run the command or walkthrough against the persistent database.
- Together with the previously recorded PostgreSQL-backed automated accounting/concurrency tests and Node UI tests, the developer accepted the Sprint 3 exit gate. Individual observed monetary values were not supplied in the report.

## Skills practiced

- Java records, nullable wrapper types, UUID value equality, and exception classes.
- Spring MVC controllers, MockMvc, Spring Security OIDC test principals, and CSRF.
- Spring services/repositories, JPA self-referencing relationships, entity ownership, and transactions.
- PostgreSQL foreign keys, Flyway migrations, Testcontainers, Maven Surefire, and Mockito's Java-agent setup.
- Domain validation, privacy-aware ownership checks, and translating domain exceptions to HTTP `ProblemDetail` responses.

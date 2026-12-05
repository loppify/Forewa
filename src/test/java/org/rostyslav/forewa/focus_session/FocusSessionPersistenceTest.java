package org.rostyslav.forewa.focus_session;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.rostyslav.forewa.auth.UserAccount.UserAccount;
import org.rostyslav.forewa.auth.UserAccount.UserAccountRepository;
import org.rostyslav.forewa.auth.UserAccount.UserAccountService;
import org.rostyslav.forewa.common.error.GlobalExceptionHandler;
import org.rostyslav.forewa.path.PathRepository;
import org.rostyslav.forewa.path.PersonalPath;
import org.rostyslav.forewa.reward.RewardDailyAccrualRepository;
import org.rostyslav.forewa.reward.RewardTransaction;
import org.rostyslav.forewa.reward.RewardTransactionRepository;
import org.rostyslav.forewa.reward.RewardTransactionType;
import org.rostyslav.forewa.reward.RewardReconciliationService;
import org.rostyslav.forewa.skill.NodeType;
import org.rostyslav.forewa.skill.SkillNode;
import org.rostyslav.forewa.skill.SkillRepository;
import org.rostyslav.forewa.skill.goal.GoalRepository;
import org.rostyslav.forewa.skill.goal.GoalStatus;
import org.rostyslav.forewa.skill.goal.SkillGoal;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Testcontainers
class FocusSessionPersistenceTest {
    private static final String FOCUS_SESSIONS = "/api/v1/focus-sessions";
    // In Berlin this is already the next day, so a UTC date would fail the snapshot test.
    private static final Instant FIXED_NOW = Instant.parse("2026-11-25T23:30:00Z");

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:latest");

    @Autowired Flyway flyway;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transactions;
    @Autowired UserAccountService accounts;
    @MockitoSpyBean UserAccountRepository users;
    @Autowired PathRepository paths;
    @Autowired SkillRepository skills;
    @Autowired GoalRepository goals;
    @MockitoSpyBean FocusSessionRepository sessions;
    @Autowired RewardDailyAccrualRepository rewardAccruals;
    @Autowired RewardTransactionRepository rewardTransactions;
    @Autowired RewardReconciliationService reconciliation;
    @Autowired MockMvc mvc;
    @Autowired GlobalExceptionHandler errors;
    @PersistenceContext EntityManager entityManager;

    @Test
    void migrationAndJpaMappingPersistAnActiveSession() {
        assertThat(flyway.info().applied())
                .extracting(info -> info.getVersion().getVersion())
                .contains("4");

        for (String column : new String[] { "status", "created_at", "updated_at", "version" }) {
            assertThat(jdbc.queryForObject("""
                            SELECT is_nullable FROM information_schema.columns
                            WHERE table_schema = 'public' AND table_name = 'focus_sessions' AND column_name = ?
                            """, String.class, column))
                    .as("%s must be required in PostgreSQL", column)
                    .isEqualTo("NO");
        }

        Fixture fixture = fixture();
        UUID sessionId = persist(fixture, FocusSessionStatus.ACTIVE);

        FocusSession reloaded = transactions.execute(status -> entityManager.find(FocusSession.class, sessionId));
        assertThat(reloaded).isNotNull();
        assertThat(reloaded.status).isEqualTo(FocusSessionStatus.ACTIVE);
        assertThat(reloaded.startedAt).isNotNull();
        assertThat(reloaded.stoppedAt).isNull();
        assertThat(reloaded.confirmedSeconds).isNull();
        assertThat(reloaded.creditedMinutes).isZero();
        assertThat(reloaded.rewardEligibleSnapshot).isTrue();
        assertThat(reloaded.rewardLocalDate).isEqualTo(LocalDate.of(2026, 11, 26));
        assertThat(reloaded.timezoneSnapshot).isEqualTo("Europe/Berlin");
        assertThat(reloaded.corrected).isFalse();
        assertThat(reloaded.createdAt).isNotNull();
        assertThat(reloaded.updatedAt).isNotNull();
        assertThat(reloaded.version).isNotNull();
    }

    @Test
    void databaseRejectsSecondActiveSessionForTheSameUser() {
        Fixture fixture = fixture();
        persist(fixture, FocusSessionStatus.ACTIVE);

        assertThatThrownBy(() -> jdbc.update("""
                        INSERT INTO focus_sessions
                          (id, user_id, skill_id, status, started_at, credited_minutes,
                           reward_eligible_snapshot, reward_local_date, timezone_snapshot, corrected,
                           created_at, updated_at, version)
                        VALUES (?, ?, ?, 'ACTIVE', now(), 0, false, ?, 'Europe/Berlin', false,
                                now(), now(), 0)
                        """, UUID.randomUUID(), fixture.user().getId(), fixture.skill().getId(), LocalDate.now()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uq_focus_session_one_active_per_user");

        assertThat(activeCount(fixture.user())).isEqualTo(1);
    }

    @Test
    void activeSessionsBelongingToDifferentUsersCanCoexist() {
        Fixture first = fixture();
        Fixture second = fixture();

        persist(first, FocusSessionStatus.ACTIVE);
        persist(second, FocusSessionStatus.ACTIVE);

        assertThat(activeCount(first.user())).isEqualTo(1);
        assertThat(activeCount(second.user())).isEqualTo(1);
    }

    @Test
    void reviewRequiredSessionDoesNotUseTheActiveSlot() {
        Fixture fixture = fixture();
        persist(fixture, FocusSessionStatus.REVIEW_REQUIRED);
        persist(fixture, FocusSessionStatus.ACTIVE);

        assertThat(activeCount(fixture.user())).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM focus_sessions WHERE user_id = ?", Long.class, fixture.user().getId()))
                .isEqualTo(2L);
    }

    @Test
    void persistedOwnershipAndStartSnapshotsCannotBeReassigned() {
        Fixture original = fixture();
        Fixture alternate = fixture();
        UUID sessionId = persist(original, FocusSessionStatus.ACTIVE);

        transactions.executeWithoutResult(transaction -> {
            FocusSession session = entityManager.find(FocusSession.class, sessionId);
            session.user = entityManager.getReference(UserAccount.class, alternate.user().getId());
            session.skill = entityManager.getReference(SkillNode.class, alternate.skill().getId());
            session.startedAt = Instant.parse("2026-11-24T12:00:00Z");
            session.rewardEligibleSnapshot = false;
            session.rewardLocalDate = LocalDate.of(2026, 11, 24);
            session.timezoneSnapshot = "UTC";
            session.status = FocusSessionStatus.REVIEW_REQUIRED;
        });

        FocusSession reloaded = transactions.execute(transaction -> entityManager.find(FocusSession.class, sessionId));
        assertThat(reloaded.user.getId()).isEqualTo(original.user().getId());
        assertThat(reloaded.skill.getId()).isEqualTo(original.skill().getId());
        assertThat(reloaded.startedAt).isEqualTo(Instant.parse("2026-11-25T23:30:00Z"));
        assertThat(reloaded.rewardEligibleSnapshot).isTrue();
        assertThat(reloaded.rewardLocalDate).isEqualTo(LocalDate.of(2026, 11, 26));
        assertThat(reloaded.timezoneSnapshot).isEqualTo("Europe/Berlin");
        assertThat(reloaded.status).isEqualTo(FocusSessionStatus.REVIEW_REQUIRED);
    }

    private long activeCount(UserAccount user) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM focus_sessions WHERE user_id = ? AND status = 'ACTIVE'",
                Long.class, user.getId());
    }

    private void assertReward(Fixture fixture, LocalDate date, int minutes, int cents, int entries) {
        var accrual = rewardAccruals.findByUser_IdAndLocalDate(fixture.user().getId(), date).orElseThrow();
        assertThat(accrual.getEligibleMinutes()).isEqualTo(minutes);
        assertThat(accrual.getEarnedCents()).isEqualTo(cents);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM reward_transaction WHERE user_id = ? AND local_date = ?
                AND type = 'FOCUS_EARNING_ADJUSTMENT'
                """, Long.class, fixture.user().getId(), date)).isEqualTo((long) entries);
        assertThat(jdbc.queryForObject("""
                SELECT coalesce(sum(amount_cents), 0) FROM reward_transaction WHERE user_id = ? AND local_date = ?
                AND type = 'FOCUS_EARNING_ADJUSTMENT'
                """, Long.class, fixture.user().getId(), date)).isEqualTo((long) cents);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void freshStartPersistsServerTimestampAndRewardSnapshots(boolean rewardEligible) throws Exception {
        Fixture fixture = fixture();
        fixture.skill().setRewardEligible(rewardEligible);
        skills.save(fixture.skill());
        addActiveGoal(fixture);

        try (var clock = mockStatic(Instant.class, CALLS_REAL_METHODS)) {
            clock.when(Instant::now).thenReturn(FIXED_NOW);
            start(fixture).andExpect(status().isOk());
        }

        FocusSession session = sessions.findByUserAndStatus(fixture.user(), FocusSessionStatus.ACTIVE).orElseThrow();
        assertThat(session.getSkill().getId()).isEqualTo(fixture.skill().getId());
        assertThat(session.getStartedAt()).isEqualTo(FIXED_NOW);
        assertThat(session.getTimezoneSnapshot()).isEqualTo("Europe/Berlin");
        assertThat(session.getRewardLocalDate()).isEqualTo(LocalDate.of(2026, 11, 26));
        assertThat(session.isRewardEligibleSnapshot()).isEqualTo(rewardEligible);
        assertThat(session.getNote()).isEqualTo("Practice note");
        assertThat(session.getConfirmedSeconds()).isNull();
        assertThat(session.getCreditedMinutes()).isZero();
    }

    @Test
    void skillRewardEligibilityDefaultsCanBeEnabledAndRejectInvalidInput() throws Exception {
        Fixture fixture = fixture();
        String path = "/api/v1/paths/" + fixture.skill().getPath().getId() + "/skills";
        mvc.perform(post(path).with(loginAs(fixture.user())).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Default\",\"nodeType\":\"TRAINABLE\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.rewardEligible").value(false));
        mvc.perform(post(path).with(loginAs(fixture.user())).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Eligible\",\"nodeType\":\"TRAINABLE\",\"rewardEligible\":true}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.rewardEligible").value(true));
        mvc.perform(post(path).with(loginAs(fixture.user())).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Category\",\"nodeType\":\"CATEGORY\",\"rewardEligible\":true}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_NODE_TYPE"));
        mvc.perform(post(path).with(loginAs(fixture.user())).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Null\",\"nodeType\":\"TRAINABLE\",\"rewardEligible\":null}"))
                .andExpect(status().isBadRequest());

        skillPatch(fixture, fixture.skill().getId(), "{\"rewardEligible\":false}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.rewardEligible").value(false));
        skillPatch(fixture, fixture.skill().getId(), "{\"name\":\"Renamed\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.rewardEligible").value(false));
        skillPatch(fixture, fixture.skill().getId(), "{\"rewardEligible\":true}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.rewardEligible").value(true));
        skillPatch(fixture, fixture.skill().getId(), "{\"rewardEligible\":null}")
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/skills/{id}", fixture.skill().getId()).with(loginAs(fixture.user())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rewardEligible").value(true));
        mvc.perform(get(path).with(loginAs(fixture.user())))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.name == 'Renamed')].rewardEligible").value(true));
    }

    @Test
    void categoryAndForeignSkillCannotBeMadeRewardEligible() throws Exception {
        Fixture owner = fixture();
        Fixture other = fixture();
        owner.skill().setNodeType(NodeType.CATEGORY);
        owner.skill().setRewardEligible(false);
        skills.save(owner.skill());
        skillPatch(owner, owner.skill().getId(), "{\"rewardEligible\":true,\"name\":\"Changed\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_NODE_TYPE"));
        skillPatch(other, owner.skill().getId(), "{\"rewardEligible\":true}")
                .andExpect(status().isNotFound());
        SkillNode saved = skills.findById(owner.skill().getId()).orElseThrow();
        assertThat(saved.getRewardEligible()).isFalse();
        assertThat(saved.getName()).isEqualTo("Practice");
    }

    @Test
    void changingEligibilityAffectsOnlyFutureStartsAndBothSessionsEarnXp() throws Exception {
        Fixture fixture = fixture();
        addActiveGoal(fixture);
        skillPatch(fixture, fixture.skill().getId(), "{\"rewardEligible\":false}").andExpect(status().isOk());
        start(fixture).andExpect(status().isOk());
        UUID firstId = sessions.findByUserAndStatus(fixture.user(), FocusSessionStatus.ACTIVE).orElseThrow().getId();
        skillPatch(fixture, fixture.skill().getId(), "{\"rewardEligible\":true}").andExpect(status().isOk());
        action(fixture, firstId, "finish", "{\"confirmedSeconds\":120}").andExpect(status().isOk());
        start(fixture).andExpect(status().isOk());
        UUID secondId = sessions.findByUserAndStatus(fixture.user(), FocusSessionStatus.ACTIVE).orElseThrow().getId();
        skillPatch(fixture, fixture.skill().getId(), "{\"rewardEligible\":false}").andExpect(status().isOk());
        action(fixture, secondId, "finish", "{\"confirmedSeconds\":180}").andExpect(status().isOk());

        assertThat(sessions.findById(firstId).orElseThrow().isRewardEligibleSnapshot()).isFalse();
        assertThat(sessions.findById(secondId).orElseThrow().isRewardEligibleSnapshot()).isTrue();
        progress(fixture, "/progress/character").andExpect(jsonPath("$.xp").value(5));
    }

    @Test
    void eligibleSessionsAccumulateAndCorrectionsAppendOnlyTheDifference() throws Exception {
        Fixture fixture = fixture();
        LocalDate date = FIXED_NOW.atZone(ZoneId.of("Europe/Berlin")).toLocalDate();
        UUID first = persist(fixture, FocusSessionStatus.ACTIVE, FIXED_NOW.minusSeconds(720));
        try (var clock = mockStatic(Instant.class, CALLS_REAL_METHODS)) {
            clock.when(Instant::now).thenReturn(FIXED_NOW);
            action(fixture, first, "finish", "{\"confirmedSeconds\":720}").andExpect(status().isOk());
            assertReward(fixture, date, 12, 0, 0);
            UUID second = persist(fixture, FocusSessionStatus.ACTIVE, FIXED_NOW.minusSeconds(480));
            action(fixture, second, "finish", "{\"confirmedSeconds\":480}").andExpect(status().isOk());
            assertReward(fixture, date, 20, 100, 1);
            action(fixture, second, "finish", "{\"confirmedSeconds\":3600}").andExpect(status().isOk());
            assertReward(fixture, date, 20, 100, 1);
            modify(fixture, second, "{\"confirmedSeconds\":540}").andExpect(status().isOk());
            assertReward(fixture, date, 21, 100, 1);
            modify(fixture, second, "{\"confirmedSeconds\":5280}").andExpect(status().isOk());
            assertReward(fixture, date, 100, 500, 2);
            modify(fixture, second, "{\"confirmedSeconds\":6000}").andExpect(status().isOk());
            assertReward(fixture, date, 112, 500, 2);
            modify(fixture, second, "{\"confirmedSeconds\":2880}").andExpect(status().isOk());
            assertReward(fixture, date, 60, 300, 3);
            assertThat(rewardTransactions.findByUser_IdOrderByCreatedAtDescIdDesc(fixture.user().getId(), PageRequest.of(0, 10)))
                    .extracting(RewardTransaction::getAmountCents).containsExactlyInAnyOrder(100, 400, -200);
        }
    }

    @Test
    void ineligibleAndDiscardedSessionsDoNotAccrueAndReviewUsesSnapshotDate() throws Exception {
        Fixture fixture = fixture();
        fixture.skill().setRewardEligible(false);
        skills.save(fixture.skill());
        UUID ineligible = persist(fixture, FocusSessionStatus.ACTIVE, FIXED_NOW.minusSeconds(720));
        try (var clock = mockStatic(Instant.class, CALLS_REAL_METHODS)) {
            clock.when(Instant::now).thenReturn(FIXED_NOW);
            action(fixture, ineligible, "finish", "{\"confirmedSeconds\":3600}").andExpect(status().isOk());
        }
        assertThat(rewardTransactions.sumAmountCentsByUserId(fixture.user().getId())).isZero();
        assertThat(rewardAccruals.findByUser_IdAndLocalDate(fixture.user().getId(), LocalDate.of(2026, 11, 26))).isEmpty();

        fixture.skill().setRewardEligible(true);
        UUID review = persist(fixture, FocusSessionStatus.REVIEW_REQUIRED, FIXED_NOW.minusSeconds(36001));
        LocalDate snapshotDate = sessions.findById(review).orElseThrow().getRewardLocalDate();
        fixture.user().setTimezone("America/Los_Angeles");
        users.save(fixture.user());
        action(fixture, review, "review", "{\"confirmedSeconds\":1200}").andExpect(status().isOk());
        assertReward(fixture, snapshotDate, 20, 100, 1);
        UUID discard = persist(fixture, FocusSessionStatus.REVIEW_REQUIRED, FIXED_NOW.minusSeconds(36001));
        action(fixture, discard, "discard", null).andExpect(status().isOk());
        assertReward(fixture, snapshotDate, 20, 100, 1);
        progress(fixture, "/progress/character").andExpect(jsonPath("$.xp").value(80));
    }

    @Test
    void rewardFailureRollsBackFocusAndAccrual() throws Exception {
        Fixture fixture = fixture();
        UUID id = persist(fixture, FocusSessionStatus.ACTIVE, Instant.now().minusSeconds(120));
        // The rejected insert is a real PostgreSQL constraint violation, not a mocked service error.
        jdbc.execute("ALTER TABLE reward_transaction ADD CONSTRAINT ck_test_reject_100 CHECK (amount_cents <> 100) NOT VALID");
        try {
            assertThatThrownBy(() -> action(fixture, id, "finish", "{\"confirmedSeconds\":1200}"))
                    .hasRootCauseInstanceOf(org.postgresql.util.PSQLException.class);
        } finally {
            jdbc.execute("ALTER TABLE reward_transaction DROP CONSTRAINT ck_test_reject_100");
        }
        FocusSession session = sessions.findById(id).orElseThrow();
        assertThat(session.getStatus()).isEqualTo(FocusSessionStatus.ACTIVE);
        assertThat(session.getConfirmedSeconds()).isNull();
        assertThat(session.getCreditedMinutes()).isZero();
        assertThat(rewardAccruals.findByUser_IdAndLocalDate(fixture.user().getId(), session.getRewardLocalDate())).isEmpty();
        assertThat(rewardTransactions.sumAmountCentsByUserId(fixture.user().getId())).isZero();
    }

    @Test
    void correctionLedgerFailureRollsBackExistingFocusAndAccrual() throws Exception {
        Fixture fixture = fixture();
        UUID id = persist(fixture, FocusSessionStatus.ACTIVE, Instant.now().minusSeconds(120));
        action(fixture, id, "finish", "{\"confirmedSeconds\":2400}").andExpect(status().isOk());
        LocalDate date = sessions.findById(id).orElseThrow().getRewardLocalDate();
        jdbc.execute("ALTER TABLE reward_transaction ADD CONSTRAINT ck_test_reject_negative CHECK (amount_cents > 0) NOT VALID");
        try {
            assertThatThrownBy(() -> modify(fixture, id, "{\"confirmedSeconds\":1200}"))
                    .hasRootCauseInstanceOf(org.postgresql.util.PSQLException.class);
        } finally {
            jdbc.execute("ALTER TABLE reward_transaction DROP CONSTRAINT ck_test_reject_negative");
        }
        assertThat(sessions.findById(id).orElseThrow().getConfirmedSeconds()).isEqualTo(2400);
        assertReward(fixture, date, 40, 200, 1);
    }

    @Test
    void correctionAfterSpendingRecordsTheDeficitWithoutChangingPastSpending() throws Exception {
        Fixture fixture = fixture();
        UUID id = persist(fixture, FocusSessionStatus.ACTIVE, Instant.now().minusSeconds(120));
        action(fixture, id, "finish", "{\"confirmedSeconds\":6000}").andExpect(status().isOk());
        LocalDate date = sessions.findById(id).orElseThrow().getRewardLocalDate();
        rewardTransactions.save(new RewardTransaction(fixture.user(), RewardTransactionType.SPEND, -500, null, "Book"));
        modify(fixture, id, "{\"confirmedSeconds\":3600}").andExpect(status().isOk());
        assertReward(fixture, date, 60, 300, 2);
        assertThat(rewardTransactions.sumAmountCentsByUserId(fixture.user().getId())).isEqualTo(-200);
        assertThat(rewardTransactions.findByUser_IdOrderByCreatedAtDescIdDesc(fixture.user().getId(), PageRequest.of(0, 10)))
                .extracting(RewardTransaction::getAmountCents).containsExactlyInAnyOrder(500, -500, -200);
        modify(fixture, id, "{\"note\":\"Note only\"}").andExpect(status().isOk());
        assertReward(fixture, date, 60, 300, 2);
    }

    @Test
    void accrualsAreIndependentAcrossDatesAndUsers() throws Exception {
        Fixture fixture = fixture();
        Fixture other = fixture();
        UUID first = persist(fixture, FocusSessionStatus.REVIEW_REQUIRED, FIXED_NOW);
        UUID second = persist(fixture, FocusSessionStatus.REVIEW_REQUIRED, FIXED_NOW.plus(Duration.ofDays(1)));
        UUID otherSession = persist(other, FocusSessionStatus.REVIEW_REQUIRED, FIXED_NOW);
        action(fixture, first, "review", "{\"confirmedSeconds\":1200}").andExpect(status().isOk());
        action(fixture, second, "review", "{\"confirmedSeconds\":2400}").andExpect(status().isOk());
        action(other, otherSession, "review", "{\"confirmedSeconds\":3600}").andExpect(status().isOk());
        assertReward(fixture, LocalDate.of(2026, 11, 26), 20, 100, 1);
        assertReward(fixture, LocalDate.of(2026, 11, 27), 40, 200, 1);
        assertReward(other, LocalDate.of(2026, 11, 26), 60, 300, 1);
        assertThat(rewardTransactions.sumAmountCentsByUserId(fixture.user().getId())).isEqualTo(300);
        assertThat(rewardTransactions.sumAmountCentsByUserId(other.user().getId())).isEqualTo(300);
    }

    @Test
    void concurrentReviewCompletionsSerializeBeforeRecalculatingTheDay() throws Exception {
        Fixture fixture = fixture();
        UUID first = persist(fixture, FocusSessionStatus.REVIEW_REQUIRED, FIXED_NOW);
        UUID second = persist(fixture, FocusSessionStatus.REVIEW_REQUIRED, FIXED_NOW);
        CyclicBarrier beforeUserLock = new CyclicBarrier(2);
        doAnswer(invocation -> {
            beforeUserLock.await(10, TimeUnit.SECONDS);
            return mockingDetails(invocation.getMock()).getMockCreationSettings().getDefaultAnswer().answer(invocation);
        }).when(users).lockForReward(fixture.user().getId());
        var executor = Executors.newFixedThreadPool(2);
        try {
            var one = executor.submit(() -> action(fixture, first, "review", "{\"confirmedSeconds\":720}"));
            var two = executor.submit(() -> action(fixture, second, "review", "{\"confirmedSeconds\":480}"));
            one.get(20, TimeUnit.SECONDS).andExpect(status().isOk());
            two.get(20, TimeUnit.SECONDS).andExpect(status().isOk());
            assertReward(fixture, LocalDate.of(2026, 11, 26), 20, 100, 1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentCorrectionsOnDifferentSessionsDoNotLoseAnAdjustment() throws Exception {
        Fixture fixture = fixture();
        UUID first = persist(fixture, FocusSessionStatus.REVIEW_REQUIRED, FIXED_NOW);
        UUID second = persist(fixture, FocusSessionStatus.REVIEW_REQUIRED, FIXED_NOW);
        action(fixture, first, "review", "{\"confirmedSeconds\":600}").andExpect(status().isOk());
        action(fixture, second, "review", "{\"confirmedSeconds\":600}").andExpect(status().isOk());
        CyclicBarrier beforeUserLock = new CyclicBarrier(2);
        doAnswer(invocation -> {
            beforeUserLock.await(10, TimeUnit.SECONDS);
            return mockingDetails(invocation.getMock()).getMockCreationSettings().getDefaultAnswer().answer(invocation);
        }).when(users).lockForReward(fixture.user().getId());
        var executor = Executors.newFixedThreadPool(2);
        try {
            var one = executor.submit(() -> modify(fixture, first, "{\"confirmedSeconds\":1200}"));
            var two = executor.submit(() -> modify(fixture, second, "{\"confirmedSeconds\":1200}"));
            one.get(20, TimeUnit.SECONDS).andExpect(status().isOk());
            two.get(20, TimeUnit.SECONDS).andExpect(status().isOk());
            assertReward(fixture, LocalDate.of(2026, 11, 26), 40, 200, 2);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void historicalReconciliationIsRepeatSafeAndKeepsXpUnchanged() throws Exception {
        Fixture fixture = fixture();
        UUID first = persist(fixture, FocusSessionStatus.COMPLETED, FIXED_NOW);
        UUID second = persist(fixture, FocusSessionStatus.COMPLETED, FIXED_NOW);
        for (UUID id : List.of(first, second)) {
            FocusSession session = sessions.findById(id).orElseThrow();
            session.setConfirmedSeconds(600);
            session.setCreditedMinutes(10);
            sessions.save(session);
        }
        UUID discarded = persist(fixture, FocusSessionStatus.DISCARDED, FIXED_NOW);
        FocusSession ignored = sessions.findById(discarded).orElseThrow();
        ignored.setCreditedMinutes(100);
        sessions.save(ignored);
        fixture.skill().setRewardEligible(false);
        UUID ineligible = persist(fixture, FocusSessionStatus.COMPLETED, FIXED_NOW);
        FocusSession ineligibleSession = sessions.findById(ineligible).orElseThrow();
        ineligibleSession.setCreditedMinutes(20);
        sessions.save(ineligibleSession);
        long xpBefore = sessions.characterXp(fixture.user().getId());

        reconciliation.reconcileAll();
        reconciliation.reconcileAll();
        assertReward(fixture, LocalDate.of(2026, 11, 26), 20, 100, 1);
        assertThat(sessions.characterXp(fixture.user().getId())).isEqualTo(xpBefore);
        modify(fixture, first, "{\"confirmedSeconds\":0}").andExpect(status().isOk())
                .andExpect(jsonPath("$.rewardDeltaCents").value(-100));
        assertReward(fixture, LocalDate.of(2026, 11, 26), 10, 0, 2);
    }

    @Test
    void historicalReconciliationIncludesArchivedSkillsAcrossUsersAndDates() {
        Fixture first = fixture();
        Fixture second = fixture();
        UUID firstDay = persist(first, FocusSessionStatus.COMPLETED, FIXED_NOW);
        UUID nextDay = persist(first, FocusSessionStatus.COMPLETED, FIXED_NOW.plus(Duration.ofDays(1)));
        UUID otherUser = persist(second, FocusSessionStatus.COMPLETED, FIXED_NOW);
        for (UUID id : List.of(firstDay, nextDay, otherUser)) {
            FocusSession session = sessions.findById(id).orElseThrow();
            session.setConfirmedSeconds(1200);
            session.setCreditedMinutes(20);
            sessions.save(session);
        }
        SkillNode archived = skills.findById(first.skill().getId()).orElseThrow();
        archived.setArchivedAt(Instant.now());
        archived.setRewardEligible(false);
        skills.save(archived);
        reconciliation.reconcileAll();
        reconciliation.reconcileAll();
        assertReward(first, LocalDate.of(2026, 11, 26), 20, 100, 1);
        assertReward(first, LocalDate.of(2026, 11, 27), 20, 100, 1);
        assertReward(second, LocalDate.of(2026, 11, 26), 20, 100, 1);
    }

    @Test
    void spendingValidationHistoryAndNegativeBalanceFollowTheLedger() throws Exception {
        Fixture fixture = fixture();
        Fixture other = fixture();
        mvc.perform(get("/api/v1/rewards").with(loginAs(fixture.user())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.balanceCents").value(0))
                .andExpect(jsonPath("$.minutesToNextReward").value(20));
        for (String invalid : List.of("{\"amountCents\":0,\"description\":\"Book\"}",
                "{\"amountCents\":-1,\"description\":\"Book\"}", "{\"amountCents\":1,\"description\":\"  \"}",
                "{\"amountCents\":2147483648,\"description\":\"Book\"}", "{\"amountCents\":1.5,\"description\":\"Book\"}")) {
            spend(fixture, invalid).andExpect(status().isBadRequest());
        }
        spend(fixture, "{\"amountCents\":1,\"description\":\"Book\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INSUFFICIENT_REWARD_BALANCE"));
        UUID id = persist(fixture, FocusSessionStatus.ACTIVE, Instant.now().minusSeconds(10));
        action(fixture, id, "finish", "{\"confirmedSeconds\":6000}").andExpect(status().isOk())
                .andExpect(jsonPath("$.rewardDeltaCents").value(500));
        spend(fixture, "{\"amountCents\":500,\"description\":\"  Book  \"}")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.amountCents").value(-500))
                .andExpect(jsonPath("$.description").value("Book"));
        modify(fixture, id, "{\"confirmedSeconds\":3600}").andExpect(status().isOk())
                .andExpect(jsonPath("$.rewardDeltaCents").value(-200));
        mvc.perform(get("/api/v1/rewards").with(loginAs(fixture.user())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.balanceCents").value(-200))
                .andExpect(jsonPath("$.earnedCentsToday").value(300));
        spend(fixture, "{\"amountCents\":1,\"description\":\"Book\"}").andExpect(status().isConflict());
        mvc.perform(get("/api/v1/rewards/transactions").with(loginAs(fixture.user())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3));
        mvc.perform(get("/api/v1/rewards/transactions").with(loginAs(other.user())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/v1/rewards/transactions?page=0&size=1").with(loginAs(fixture.user())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/v1/rewards/transactions?size=101").with(loginAs(fixture.user())))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/rewards")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/rewards/spends").with(loginAs(fixture.user()))
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void concurrentSpendsCannotOverdraw() throws Exception {
        Fixture fixture = fixture();
        rewardTransactions.save(new RewardTransaction(fixture.user(), RewardTransactionType.FOCUS_EARNING_ADJUSTMENT,
                100, LocalDate.of(2026, 11, 26), null));
        CyclicBarrier barrier = new CyclicBarrier(2);
        doAnswer(invocation -> {
            barrier.await(10, TimeUnit.SECONDS);
            return mockingDetails(invocation.getMock()).getMockCreationSettings().getDefaultAnswer().answer(invocation);
        }).when(users).lockForReward(fixture.user().getId());
        var executor = Executors.newFixedThreadPool(2);
        try {
            var one = executor.submit(() -> spend(fixture, "{\"amountCents\":100,\"description\":\"First\"}"));
            var two = executor.submit(() -> spend(fixture, "{\"amountCents\":100,\"description\":\"Second\"}"));
            assertThat(List.of(one.get(20, TimeUnit.SECONDS), two.get(20, TimeUnit.SECONDS)))
                    .extracting(result -> result.andReturn().getResponse().getStatus()).containsExactlyInAnyOrder(201, 409);
            assertThat(rewardTransactions.sumAmountCentsByUserId(fixture.user().getId())).isZero();
        } finally { executor.shutdownNow(); }
    }

    @Test
    void simultaneousCorrectionAndSpendSerializeAgainstTheSameBalance() throws Exception {
        Fixture fixture = fixture();
        UUID id = persist(fixture, FocusSessionStatus.ACTIVE, Instant.now().minusSeconds(10));
        action(fixture, id, "finish", "{\"confirmedSeconds\":1200}").andExpect(status().isOk());
        CyclicBarrier barrier = new CyclicBarrier(2);
        doAnswer(invocation -> {
            barrier.await(10, TimeUnit.SECONDS);
            return mockingDetails(invocation.getMock()).getMockCreationSettings().getDefaultAnswer().answer(invocation);
        }).when(users).lockForReward(fixture.user().getId());
        var executor = Executors.newFixedThreadPool(2);
        try {
            var correction = executor.submit(() -> modify(fixture, id, "{\"confirmedSeconds\":0}"));
            var purchase = executor.submit(() -> spend(fixture, "{\"amountCents\":100,\"description\":\"Book\"}"));
            correction.get(20, TimeUnit.SECONDS).andExpect(status().isOk());
            int purchaseStatus = purchase.get(20, TimeUnit.SECONDS).andReturn().getResponse().getStatus();
            assertThat(purchaseStatus).isIn(201, 409);
            assertThat(rewardTransactions.sumAmountCentsByUserId(fixture.user().getId()))
                    .isEqualTo(purchaseStatus == 201 ? -100 : 0);
            assertReward(fixture, sessions.findById(id).orElseThrow().getRewardLocalDate(), 0, 0, 2);
        } finally { executor.shutdownNow(); }
    }

    @Test
    void completeRewardLoopReconcilesEarningsSpendingCorrectionsAndDeficitRecovery() throws Exception {
        Fixture fixture = fixture();
        Instant now = Instant.now();
        LocalDate date = now.atZone(ZoneId.of("Europe/Berlin")).toLocalDate();
        UUID first = persist(fixture, FocusSessionStatus.ACTIVE, now.minusSeconds(1));
        action(fixture, first, "finish", "{\"confirmedSeconds\":720}").andExpect(status().isOk());
        UUID second = persist(fixture, FocusSessionStatus.ACTIVE, now.minusSeconds(1));
        action(fixture, second, "finish", "{\"confirmedSeconds\":480}").andExpect(status().isOk());
        UUID longSession = persist(fixture, FocusSessionStatus.ACTIVE, now.minusSeconds(1));
        action(fixture, longSession, "finish", "{\"confirmedSeconds\":4800}").andExpect(status().isOk());
        assertReward(fixture, date, 100, 500, 2);
        fixture.skill().setRewardEligible(false);
        UUID ineligible = persist(fixture, FocusSessionStatus.ACTIVE, now.minusSeconds(1));
        action(fixture, ineligible, "finish", "{\"confirmedSeconds\":1200}").andExpect(status().isOk());
        progress(fixture, "/progress/character").andExpect(jsonPath("$.xp").value(120));
        spend(fixture, "{\"amountCents\":200,\"description\":\"Book\"}").andExpect(status().isCreated());
        modify(fixture, longSession, "{\"confirmedSeconds\":2400}").andExpect(status().isOk())
                .andExpect(jsonPath("$.rewardDeltaCents").value(-200));
        assertReward(fixture, date, 60, 300, 3);
        spend(fixture, "{\"amountCents\":200,\"description\":\"Too much\"}").andExpect(status().isConflict());
        spend(fixture, "{\"amountCents\":100,\"description\":\"Tea\"}").andExpect(status().isCreated());
        modify(fixture, longSession, "{\"confirmedSeconds\":1200}").andExpect(status().isOk());
        assertThat(rewardTransactions.sumAmountCentsByUserId(fixture.user().getId())).isEqualTo(-100);
        fixture.skill().setRewardEligible(true);
        UUID recovery = persist(fixture, FocusSessionStatus.ACTIVE, now.minusSeconds(1));
        action(fixture, recovery, "finish", "{\"confirmedSeconds\":1200}").andExpect(status().isOk());
        assertThat(rewardTransactions.sumAmountCentsByUserId(fixture.user().getId())).isZero();
        UUID later = persist(fixture, FocusSessionStatus.ACTIVE, now.minusSeconds(1));
        action(fixture, later, "finish", "{\"confirmedSeconds\":1200}").andExpect(status().isOk());
        assertReward(fixture, date, 80, 400, 6);
        assertThat(rewardTransactions.sumAmountCentsByUserId(fixture.user().getId())).isEqualTo(100);
        progress(fixture, "/progress/character").andExpect(jsonPath("$.xp").value(100));
    }

    @Test
    void startRejectsAnOwnedCategory() throws Exception {
        Fixture fixture = fixture();
        fixture.skill().setNodeType(NodeType.CATEGORY);
        fixture.skill().setRewardEligible(false);
        skills.save(fixture.skill());

        start(fixture).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SKILL_NOT_TRAINABLE"));
        assertThat(activeCount(fixture.user())).isZero();
    }

    @Test
    void startRejectsAnArchivedSkillEvenWithAnActiveGoal() throws Exception {
        Fixture fixture = fixture();
        addActiveGoal(fixture);
        SkillNode archived = skills.findById(fixture.skill().getId()).orElseThrow();
        archived.setArchivedAt(Instant.now());
        skills.save(archived);

        start(fixture).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
        assertThat(activeCount(fixture.user())).isZero();
    }

    @Test
    void startDoesNotExposeOrUseAnotherUsersSkill() throws Exception {
        Fixture requester = fixture();
        Fixture owner = fixture();
        addActiveGoal(owner);

        start(requester.user(), owner.skill().getId()).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
        assertThat(activeCount(requester.user())).isZero();
        assertThat(activeCount(owner.user())).isZero();
    }

    @Test
    void startRejectsMissingAndUnrecognizedTimezones() throws Exception {
        for (String timezone : new String[] {null, "Mars/Olympus"}) {
            Fixture fixture = fixture();
            fixture.user().setTimezone(timezone);
            users.save(fixture.user());
            addActiveGoal(fixture);

            start(fixture).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_TIMEZONE"));
            assertThat(activeCount(fixture.user())).isZero();
        }
    }

    @Test
    void ownedSkillWithOnlyAPlannedGoalReturnsTheDomainConflict() throws Exception {
        Fixture fixture = fixture();
        addGoal(fixture, GoalStatus.PLANNED);

        start(fixture).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACTIVE_GOAL_REQUIRED"));
        assertThat(activeCount(fixture.user())).isZero();
    }

    @Test
    void concurrentStartsReachTheDatabaseAndOnlyOneSucceeds() throws Exception {
        Fixture fixture = fixture();
        addActiveGoal(fixture);

        // Wait until both requests have passed the service checks, then let both use the real repository.
        CyclicBarrier beforeInsert = new CyclicBarrier(2);
        doAnswer(invocation -> {
            beforeInsert.await(10, TimeUnit.SECONDS);
            // The spy's default answer delegates to Spring Data's repository proxy.
            return mockingDetails(invocation.getMock()).getMockCreationSettings()
                    .getDefaultAnswer().answer(invocation);
        }).when(sessions).save(any(FocusSession.class));

        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> start(fixture));
            var second = executor.submit(() -> start(fixture));
            var responses = List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
            assertThat(responses).extracting(result -> result.andReturn().getResponse().getStatus())
                    .containsExactlyInAnyOrder(200, 409);
            var conflict = responses.stream()
                    .filter(result -> result.andReturn().getResponse().getStatus() == 409)
                    .findFirst().orElseThrow();
            conflict.andExpect(jsonPath("$.code").value("FOCUS_ALREADY_ACTIVE"));
            assertThat(conflict.andReturn().getResponse().getContentAsString())
                    .doesNotContain("uq_focus_session_one_active_per_user");
            assertThat(activeCount(fixture.user())).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void currentSessionReturnsTheSameTimerAndDisplayDataOnRefresh() throws Exception {
        Fixture fixture = fixture();
        var goal = addActiveGoal(fixture);
        Fixture otherUser = fixture();
        addActiveGoal(otherUser);
        start(otherUser).andExpect(status().isOk());
        start(fixture).andExpect(status().isOk());
        FocusSession session = sessions.findByUserAndStatus(fixture.user(), FocusSessionStatus.ACTIVE).orElseThrow();

        for (int request = 0; request < 2; request++) {
            current(fixture).andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(session.getId().toString()))
                    .andExpect(jsonPath("$.skillId").value(fixture.skill().getId().toString()))
                    .andExpect(jsonPath("$.skillName").value(fixture.skill().getName()))
                    .andExpect(jsonPath("$.goalSummary.id").value(goal.getId().toString()))
                    .andExpect(jsonPath("$.goalSummary.title").value(goal.getTitle()))
                    .andExpect(jsonPath("$.status").value("ACTIVE"))
                    .andExpect(jsonPath("$.startedAt").value(session.getStartedAt().toString()))
                    .andExpect(jsonPath("$.note").value("Practice note"));
        }
    }

    @Test
    void currentSessionAtExactlyTenHoursStaysActive() throws Exception {
        Fixture fixture = fixture();
        addActiveGoal(fixture);
        Instant startedAt = FIXED_NOW.minus(Duration.ofHours(10));
        UUID id = persist(fixture, FocusSessionStatus.ACTIVE, startedAt);

        try (var clock = mockStatic(Instant.class, CALLS_REAL_METHODS)) {
            clock.when(Instant::now).thenReturn(FIXED_NOW);
            current(fixture).andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(id.toString()))
                    .andExpect(jsonPath("$.status").value("ACTIVE"));
            start(fixture).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("FOCUS_ALREADY_ACTIVE"));
        }

        FocusSession reloaded = sessions.findById(id).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(FocusSessionStatus.ACTIVE);
        assertThat(reloaded.getStoppedAt()).isNull();
        assertThat(reloaded.getRawElapsedSeconds()).isNull();
    }

    @Test
    void currentSessionOverTenHoursPersistsReviewWithoutCreditAndFreesTheActiveSlot() throws Exception {
        Fixture fixture = fixture();
        addActiveGoal(fixture);
        Instant startedAt = FIXED_NOW.minus(Duration.ofHours(10)).minusSeconds(1);
        UUID id = persist(fixture, FocusSessionStatus.ACTIVE, startedAt);

        try (var clock = mockStatic(Instant.class, CALLS_REAL_METHODS)) {
            clock.when(Instant::now).thenReturn(FIXED_NOW);
            current(fixture).andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(id.toString()))
                    .andExpect(jsonPath("$.status").value("REVIEW_REQUIRED"))
                    .andExpect(jsonPath("$.startedAt").value(startedAt.toString()));
        }

        FocusSession reloaded = sessions.findById(id).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(FocusSessionStatus.REVIEW_REQUIRED);
        assertThat(reloaded.getStoppedAt()).isEqualTo(FIXED_NOW);
        assertThat(reloaded.getRawElapsedSeconds()).isEqualTo(36_001);
        assertThat(reloaded.getConfirmedSeconds()).isNull();
        assertThat(reloaded.getCreditedMinutes()).isZero();
        assertThat(activeCount(fixture.user())).isZero();

        start(fixture).andExpect(status().isOk());
        FocusSession active = sessions.findByUserAndStatus(fixture.user(), FocusSessionStatus.ACTIVE).orElseThrow();
        assertThat(active.getId()).isNotEqualTo(id);
        assertThat(sessions.findById(id).orElseThrow().getStatus()).isEqualTo(FocusSessionStatus.REVIEW_REQUIRED);
    }

    @Test
    void currentWithoutSessionIsNoContentAndClosedGoalDoesNotBreakTimer() throws Exception {
        Fixture fixture = fixture();
        current(fixture).andExpect(status().isNoContent());
        SkillGoal goal = addActiveGoal(fixture);
        start(fixture).andExpect(status().isOk());
        goal.setStatus(GoalStatus.ABANDONED);
        goals.save(goal);
        current(fixture).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.goalSummary").doesNotExist());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 59, 60, 119, 120, 36000})
    void finishPersistsCorrectedDurationAtBoundaries(int seconds) throws Exception {
        Fixture fixture = fixture();
        UUID id = persist(fixture, FocusSessionStatus.ACTIVE, FIXED_NOW.minusSeconds(125));
        try (var clock = mockStatic(Instant.class, CALLS_REAL_METHODS)) {
            clock.when(Instant::now).thenReturn(FIXED_NOW);
            action(fixture, id, "finish", "{\"confirmedSeconds\":" + seconds + ",\"note\":\"Finished\"}")
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"))
                    .andExpect(jsonPath("$.rawElapsedSeconds").value(125))
                    .andExpect(jsonPath("$.confirmedSeconds").value(seconds))
                    .andExpect(jsonPath("$.creditedMinutes").value(seconds / 60))
                    .andExpect(jsonPath("$.corrected").value(true))
                    .andExpect(jsonPath("$.note").value("Finished"));
        }
        FocusSession saved = sessions.findById(id).orElseThrow();
        assertThat(saved.getConfirmedSeconds()).isEqualTo(seconds);
        assertThat(saved.getRawElapsedSeconds()).isEqualTo(125);
        assertThat(saved.getCreditedMinutes()).isEqualTo(seconds / 60);
        assertThat(saved.getStoppedAt()).isEqualTo(FIXED_NOW);
    }

    @Test
    void defaultFinishIsIdempotentAndKeepsOriginalResult() throws Exception {
        Fixture fixture = fixture();
        UUID id = persist(fixture, FocusSessionStatus.ACTIVE, FIXED_NOW.minusSeconds(119));
        try (var clock = mockStatic(Instant.class, CALLS_REAL_METHODS)) {
            clock.when(Instant::now).thenReturn(FIXED_NOW);
            action(fixture, id, "finish", "{}").andExpect(status().isOk())
                    .andExpect(jsonPath("$.confirmedSeconds").value(119))
                    .andExpect(jsonPath("$.creditedMinutes").value(1))
                    .andExpect(jsonPath("$.corrected").value(false));
            action(fixture, id, "finish", "{\"confirmedSeconds\":36000,\"note\":\"ignored\"}")
                    .andExpect(status().isOk()).andExpect(jsonPath("$.confirmedSeconds").value(119))
                    .andExpect(jsonPath("$.creditedMinutes").value(1));
        }
    }

    @Test
    void finishAtExactlyTenHoursCompletesNormally() throws Exception {
        Fixture fixture = fixture();
        UUID id = persist(fixture, FocusSessionStatus.ACTIVE, FIXED_NOW.minusSeconds(36000));
        try (var clock = mockStatic(Instant.class, CALLS_REAL_METHODS)) {
            clock.when(Instant::now).thenReturn(FIXED_NOW);
            action(fixture, id, "finish", "{}").andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("COMPLETED"))
                    .andExpect(jsonPath("$.confirmedSeconds").value(36000))
                    .andExpect(jsonPath("$.creditedMinutes").value(600));
        }
    }

    @Test
    void reviewAcceptsZeroSeconds() throws Exception {
        Fixture fixture = fixture();
        UUID id = persist(fixture, FocusSessionStatus.REVIEW_REQUIRED, Instant.now().minusSeconds(36001));
        action(fixture, id, "review", "{\"confirmedSeconds\":0}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.creditedMinutes").value(0))
                .andExpect(jsonPath("$.corrected").value(true));
        assertThat(sessions.findById(id).orElseThrow().getConfirmedSeconds()).isZero();
    }

    @Test
    void staleFinishRequiresReviewThenReviewCompletesWithoutBlockingAnotherStart() throws Exception {
        Fixture fixture = fixture();
        addActiveGoal(fixture);
        UUID id = persist(fixture, FocusSessionStatus.ACTIVE, FIXED_NOW.minusSeconds(36001));
        try (var clock = mockStatic(Instant.class, CALLS_REAL_METHODS)) {
            clock.when(Instant::now).thenReturn(FIXED_NOW);
            action(fixture, id, "finish", "{}").andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("REVIEW_REQUIRED"))
                    .andExpect(jsonPath("$.rawElapsedSeconds").value(36001))
                    .andExpect(jsonPath("$.creditedMinutes").value(0));
        }
        action(fixture, id, "finish", "{}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FOCUS_REVIEW_REQUIRED"));
        start(fixture).andExpect(status().isOk());
        action(fixture, id, "review", "{\"confirmedSeconds\":36000,\"correctionNote\":\"Forgot\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.creditedMinutes").value(600))
                .andExpect(jsonPath("$.corrected").value(true))
                .andExpect(jsonPath("$.correctionNote").value("Forgot"));
        FocusSession saved = sessions.findById(id).orElseThrow();
        assertThat(saved.getConfirmedSeconds()).isEqualTo(36000);
        assertThat(saved.getStoppedAt()).isEqualTo(FIXED_NOW);
        assertThat(activeCount(fixture.user())).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 36001})
    void invalidDurationsLeaveFinishAndReviewUnchanged(int seconds) throws Exception {
        Fixture fixture = fixture();
        UUID active = persist(fixture, FocusSessionStatus.ACTIVE, Instant.now().minusSeconds(10));
        UUID review = persist(fixture, FocusSessionStatus.REVIEW_REQUIRED, Instant.now().minusSeconds(36001));
        String body = "{\"confirmedSeconds\":" + seconds + "}";
        for (String operation : List.of("finish", "review")) {
            UUID id = operation.equals("finish") ? active : review;
            action(fixture, id, operation, body).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_FOCUS_DURATION"));
        }
        action(fixture, review, "review", "{}").andExpect(status().isBadRequest());
        assertThat(sessions.findById(active).orElseThrow().getStatus()).isEqualTo(FocusSessionStatus.ACTIVE);
        assertThat(sessions.findById(review).orElseThrow().getStatus()).isEqualTo(FocusSessionStatus.REVIEW_REQUIRED);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "REVIEW_REQUIRED"})
    void discardAllowedStatesWithoutCredit(String state) throws Exception {
        Fixture fixture = fixture();
        UUID id = persist(fixture, FocusSessionStatus.valueOf(state), Instant.now().minusSeconds(120));
        if (state.equals("REVIEW_REQUIRED")) {
            FocusSession session = sessions.findById(id).orElseThrow();
            session.setStoppedAt(Instant.now());
            session.setRawElapsedSeconds(120);
            sessions.save(session);
        }
        action(fixture, id, "discard", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISCARDED"))
                .andExpect(jsonPath("$.creditedMinutes").value(0));
        FocusSession saved = sessions.findById(id).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(FocusSessionStatus.DISCARDED);
        assertThat(saved.getStoppedAt()).isNotNull();
        assertThat(saved.getConfirmedSeconds()).isNull();
        action(fixture, id, "finish", "{}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FOCUS_NOT_ACTIVE"));
        action(fixture, id, "discard", null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_FOCUS_TRANSITION"));
    }

    @Test
    void lifecycleOperationsEnforceOwnershipAndTransitions() throws Exception {
        Fixture owner = fixture();
        Fixture other = fixture();
        UUID id = persist(owner, FocusSessionStatus.ACTIVE, Instant.now().minusSeconds(10));
        for (String operation : List.of("finish", "review", "discard")) {
            action(other, id, operation, operation.equals("discard") ? null : "{\"confirmedSeconds\":60}")
                    .andExpect(status().isNotFound());
        }
        action(owner, id, "review", "{\"confirmedSeconds\":60}").andExpect(status().isConflict());
        action(owner, id, "finish", "{}").andExpect(status().isOk());
        action(owner, id, "discard", null).andExpect(status().isConflict());
        action(owner, id, "review", "{\"confirmedSeconds\":60}").andExpect(status().isConflict());
    }

    @Test
    void concurrentCorrectionsSerializeAndKeepDurationAndCreditConsistent() throws Exception {
        Fixture fixture = fixture();
        UUID id = persist(fixture, FocusSessionStatus.ACTIVE, Instant.now().minusSeconds(120));
        action(fixture, id, "finish", "{\"confirmedSeconds\":120}").andExpect(status().isOk());
        CyclicBarrier barrier = new CyclicBarrier(2);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> { barrier.await(); return modify(fixture, id, "{\"confirmedSeconds\":60}"); });
            var second = executor.submit(() -> { barrier.await(); return modify(fixture, id, "{\"confirmedSeconds\":180}"); });
            first.get(20, TimeUnit.SECONDS).andExpect(status().isOk());
            second.get(20, TimeUnit.SECONDS).andExpect(status().isOk());
            FocusSession saved = sessions.findById(id).orElseThrow();
            assertThat(saved.getConfirmedSeconds()).isIn(60, 180);
            assertThat(saved.getCreditedMinutes()).isEqualTo(saved.getConfirmedSeconds() / 60);
            assertThat(saved.isCorrected()).isTrue();
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentFinishesReturnTheSamePersistedResult() throws Exception {
        Fixture fixture = fixture();
        UUID id = persist(fixture, FocusSessionStatus.ACTIVE, Instant.now().minusSeconds(120));
        CyclicBarrier barrier = new CyclicBarrier(2);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> { barrier.await(); return action(fixture, id, "finish", "{\"confirmedSeconds\":60}"); });
            var second = executor.submit(() -> { barrier.await(); return action(fixture, id, "finish", "{\"confirmedSeconds\":120}"); });
            var one = first.get(20, TimeUnit.SECONDS).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            var two = second.get(20, TimeUnit.SECONDS).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(one).isEqualTo(two);
            FocusSession saved = sessions.findById(id).orElseThrow();
            assertThat(saved.getStatus()).isEqualTo(FocusSessionStatus.COMPLETED);
            assertThat(saved.getCreditedMinutes()).isIn(1, 2);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentStaleReadAndFinishKeepOneReviewState() throws Exception {
        Fixture fixture = fixture();
        addActiveGoal(fixture);
        UUID id = persist(fixture, FocusSessionStatus.ACTIVE, Instant.now().minusSeconds(36060));
        CyclicBarrier barrier = new CyclicBarrier(2);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var read = executor.submit(() -> { barrier.await(); return current(fixture); });
            var finish = executor.submit(() -> { barrier.await(); return action(fixture, id, "finish", "{}"); });
            int readStatus = read.get(20, TimeUnit.SECONDS).andReturn().getResponse().getStatus();
            int finishStatus = finish.get(20, TimeUnit.SECONDS).andReturn().getResponse().getStatus();
            assertThat(readStatus).isIn(200, 204);
            assertThat(finishStatus).isIn(200, 409);
            FocusSession saved = sessions.findById(id).orElseThrow();
            assertThat(saved.getStatus()).isEqualTo(FocusSessionStatus.REVIEW_REQUIRED);
            assertThat(saved.getRawElapsedSeconds()).isGreaterThanOrEqualTo(36060);
            assertThat(saved.getCreditedMinutes()).isZero();
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void completedSessionPatchPreservesOmittedValuesAndRecalculatesCredit() throws Exception {
        Fixture fixture = fixture();
        UUID id = persist(fixture, FocusSessionStatus.ACTIVE, Instant.now().minusSeconds(120));
        action(fixture, id, "finish", "{\"confirmedSeconds\":120,\"note\":\"Original\"}")
                .andExpect(status().isOk());
        FocusSession before = sessions.findById(id).orElseThrow();

        modify(fixture, id, "{\"note\":\"Updated\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.confirmedSeconds").value(120))
                .andExpect(jsonPath("$.creditedMinutes").value(2))
                .andExpect(jsonPath("$.note").value("Updated"));
        modify(fixture, id, "{\"confirmedSeconds\":359,\"correctionNote\":\"Longer\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.creditedMinutes").value(5))
                .andExpect(jsonPath("$.corrected").value(true));
        modify(fixture, id, "{\"confirmedSeconds\":59}").andExpect(status().isOk())
                .andExpect(jsonPath("$.creditedMinutes").value(0))
                .andExpect(jsonPath("$.correctionNote").value("Longer"));
        modify(fixture, id, "{\"confirmedSeconds\":0,\"note\":null}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.confirmedSeconds").value(0))
                .andExpect(jsonPath("$.note").doesNotExist());

        FocusSession after = sessions.findById(id).orElseThrow();
        assertThat(after.getStartedAt()).isEqualTo(before.getStartedAt());
        assertThat(after.getStoppedAt()).isEqualTo(before.getStoppedAt());
        assertThat(after.getRawElapsedSeconds()).isEqualTo(before.getRawElapsedSeconds());
        assertThat(after.getRewardLocalDate()).isEqualTo(before.getRewardLocalDate());
        assertThat(after.getTimezoneSnapshot()).isEqualTo(before.getTimezoneSnapshot());
        assertThat(after.isRewardEligibleSnapshot()).isEqualTo(before.isRewardEligibleSnapshot());
        assertThat(after.getCorrectionNote()).isEqualTo("Longer");
    }

    @Test
    void patchRejectsInvalidOrForbiddenFieldsWithoutMutatingSession() throws Exception {
        Fixture fixture = fixture();
        UUID id = persist(fixture, FocusSessionStatus.ACTIVE, Instant.now().minusSeconds(120));
        action(fixture, id, "finish", "{\"confirmedSeconds\":120,\"note\":\"Original\"}")
                .andExpect(status().isOk());
        for (String body : List.of("{\"confirmedSeconds\":-1}", "{\"confirmedSeconds\":36001}",
                "{\"confirmedSeconds\":null}", "{\"status\":\"ACTIVE\",\"note\":\"Changed\"}")) {
            modify(fixture, id, body).andExpect(status().isBadRequest());
        }
        FocusSession saved = sessions.findById(id).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(FocusSessionStatus.COMPLETED);
        assertThat(saved.getConfirmedSeconds()).isEqualTo(120);
        assertThat(saved.getNote()).isEqualTo("Original");
    }

    @Test
    void patchRequiresOwnerAndCompletedState() throws Exception {
        Fixture fixture = fixture();
        Fixture other = fixture();
        for (FocusSessionStatus state : List.of(FocusSessionStatus.ACTIVE, FocusSessionStatus.REVIEW_REQUIRED,
                FocusSessionStatus.DISCARDED)) {
            UUID id = persist(fixture, state, Instant.now().minusSeconds(120));
            modify(fixture, id, "{\"confirmedSeconds\":60}").andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("INVALID_FOCUS_TRANSITION"));
            assertThat(sessions.findById(id).orElseThrow().getStatus()).isEqualTo(state);
        }
        UUID completed = persist(fixture, FocusSessionStatus.COMPLETED, Instant.now().minusSeconds(120));
        modify(other, completed, "{\"confirmedSeconds\":60}").andExpect(status().isNotFound());
    }

    @Test
    void progressDerivesOnlyCompletedCreditAndTracksCorrectionsAcrossHierarchy() throws Exception {
        Fixture fixture = fixture();
        SkillNode category = new SkillNode();
        category.setPath(fixture.skill().getPath());
        category.setName("Category");
        category.setNodeType(NodeType.CATEGORY);
        category = skills.save(category);
        SkillNode nested = new SkillNode();
        nested.setPath(fixture.skill().getPath());
        nested.setParent(category);
        nested.setName("Nested category");
        nested.setNodeType(NodeType.CATEGORY);
        nested = skills.save(nested);
        fixture.skill().setParent(nested);
        skills.save(fixture.skill());
        SkillNode secondSkill = new SkillNode();
        secondSkill.setPath(fixture.skill().getPath());
        secondSkill.setParent(category);
        secondSkill.setName("Second");
        secondSkill.setNodeType(NodeType.TRAINABLE);
        secondSkill = skills.save(secondSkill);
        Fixture second = new Fixture(fixture.user(), secondSkill);

        UUID completed = persist(fixture, FocusSessionStatus.ACTIVE, Instant.now().minusSeconds(120));
        action(fixture, completed, "finish", "{\"confirmedSeconds\":120}").andExpect(status().isOk());
        UUID completedSecond = persist(second, FocusSessionStatus.ACTIVE, Instant.now().minusSeconds(180));
        action(second, completedSecond, "finish", "{\"confirmedSeconds\":180}").andExpect(status().isOk());
        // Even malformed historic data with nonzero credit in non-completed states must not contribute.
        for (FocusSessionStatus state : List.of(FocusSessionStatus.ACTIVE, FocusSessionStatus.REVIEW_REQUIRED, FocusSessionStatus.DISCARDED)) {
            UUID id = persist(fixture, state, Instant.now().minusSeconds(120));
            FocusSession session = sessions.findById(id).orElseThrow();
            session.setCreditedMinutes(99);
            sessions.save(session);
        }

        progress(fixture, "/progress/character").andExpect(jsonPath("$.xp").value(5));
        progress(fixture, "/progress/character").andExpect(jsonPath("$.level").value(1))
                .andExpect(jsonPath("$.currentThreshold").value(0))
                .andExpect(jsonPath("$.nextThreshold").value(219))
                .andExpect(jsonPath("$.xpIntoLevel").value(5))
                .andExpect(jsonPath("$.xpNeededToNext").value(214));
        progress(fixture, "/skills/" + fixture.skill().getId() + "/progress").andExpect(jsonPath("$.xp").value(2));
        progress(fixture, "/skills/" + secondSkill.getId() + "/progress").andExpect(jsonPath("$.xp").value(3));
        progress(fixture, "/skills/" + nested.getId() + "/progress").andExpect(jsonPath("$.xp").value(2));
        progress(fixture, "/skills/" + category.getId() + "/progress").andExpect(jsonPath("$.xp").value(5));
        progress(fixture, "/paths/" + fixture.skill().getPath().getId() + "/progress").andExpect(jsonPath("$.xp").value(5));

        modify(fixture, completed, "{\"confirmedSeconds\":0}").andExpect(status().isOk());
        progress(fixture, "/progress/character").andExpect(jsonPath("$.xp").value(3));
        progress(fixture, "/skills/" + category.getId() + "/progress").andExpect(jsonPath("$.xp").value(3));
        SkillNode archived = skills.findById(fixture.skill().getId()).orElseThrow();
        archived.setArchivedAt(Instant.now());
        skills.save(archived);
        progress(fixture, "/skills/" + fixture.skill().getId() + "/progress").andExpect(jsonPath("$.xp").value(0));
        progress(fixture, "/paths/" + fixture.skill().getPath().getId() + "/progress").andExpect(jsonPath("$.xp").value(3));
        secondSkill.setArchivedAt(Instant.now());
        skills.save(secondSkill);
        progress(fixture, "/skills/" + secondSkill.getId() + "/progress").andExpect(jsonPath("$.xp").value(3));
        progress(fixture, "/skills/" + category.getId() + "/progress").andExpect(jsonPath("$.xp").value(3));
    }

    @Test
    void progressIsPrivateAndEmptyTotalsAreZero() throws Exception {
        Fixture owner = fixture();
        Fixture other = fixture();
        UUID completed = persist(owner, FocusSessionStatus.ACTIVE, Instant.now().minusSeconds(120));
        action(owner, completed, "finish", "{\"confirmedSeconds\":120}").andExpect(status().isOk());
        progress(other, "/progress/character").andExpect(jsonPath("$.xp").value(0));
        progress(owner, "/skills/" + owner.skill().getId() + "/progress").andExpect(jsonPath("$.xp").value(2));
        progress(other, "/skills/" + other.skill().getId() + "/progress").andExpect(jsonPath("$.xp").value(0));
        mvc.perform(get("/api/v1/skills/{id}/progress", owner.skill().getId()).with(loginAs(other.user())))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/paths/{id}/progress", owner.skill().getPath().getId()).with(loginAs(other.user())))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/progress/character")).andExpect(status().isUnauthorized());
    }

    @Test
    void reviewListSurvivesReloadAndIsScopedToCurrentUser() throws Exception {
        Fixture owner = fixture();
        Fixture other = fixture();
        UUID review = persist(owner, FocusSessionStatus.REVIEW_REQUIRED, Instant.now().minusSeconds(36001));
        FocusSession session = sessions.findById(review).orElseThrow();
        session.setRawElapsedSeconds(36001);
        sessions.save(session);
        persist(other, FocusSessionStatus.REVIEW_REQUIRED, Instant.now().minusSeconds(36002));
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(get("/api/v1/focus-sessions/review-required").with(loginAs(owner.user())))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].id").value(review.toString()))
                    .andExpect(jsonPath("$[0].skillName").value(owner.skill().getName()))
                    .andExpect(jsonPath("$[0].rawElapsedSeconds").value(36001));
        }
        action(owner, review, "review", "{\"confirmedSeconds\":60}").andExpect(status().isOk());
        mvc.perform(get("/api/v1/focus-sessions/review-required").with(loginAs(owner.user())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/v1/focus-sessions/review-required")).andExpect(status().isUnauthorized());
    }

    @Test
    void recentCompletedHistoryIsOwnerScopedAndReflectsCorrections() throws Exception {
        Fixture owner = fixture();
        Fixture other = fixture();
        UUID id = persist(owner, FocusSessionStatus.ACTIVE, Instant.now().minusSeconds(120));
        action(owner, id, "finish", "{\"confirmedSeconds\":120,\"note\":\"Practice\"}").andExpect(status().isOk());
        modify(owner, id, "{\"confirmedSeconds\":60}").andExpect(status().isOk());
        mvc.perform(get("/api/v1/focus-sessions/recent-completed").with(loginAs(owner.user())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(id.toString()))
                .andExpect(jsonPath("$[0].skillName").value(owner.skill().getName()))
                .andExpect(jsonPath("$[0].confirmedSeconds").value(60))
                .andExpect(jsonPath("$[0].creditedMinutes").value(1))
                .andExpect(jsonPath("$[0].note").value("Practice"));
        mvc.perform(get("/api/v1/focus-sessions/recent-completed").with(loginAs(other.user())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void staleSessionMovesToReviewAndSecondStartReturnsTheSameConflictCode() throws Exception {
        Fixture fixture = fixture();
        addActiveGoal(fixture);
        UUID staleId = persist(fixture, FocusSessionStatus.ACTIVE, Instant.now().minusSeconds(43_200));

        start(fixture).andExpect(status().isOk());
        FocusSession stale = sessions.findById(staleId).orElseThrow();
        assertThat(stale.getStatus()).isEqualTo(FocusSessionStatus.REVIEW_REQUIRED);
        assertThat(stale.getRawElapsedSeconds()).isGreaterThanOrEqualTo(43_200);
        FocusSession active = sessions.findByUserAndStatus(fixture.user(), FocusSessionStatus.ACTIVE).orElseThrow();
        assertThat(active.getId()).isNotEqualTo(staleId);
        assertThat(active.getNote()).isEqualTo("Practice note");
        assertThat(active.getTimezoneSnapshot()).isEqualTo("Europe/Berlin");
        assertThat(active.isRewardEligibleSnapshot()).isTrue();

        start(fixture).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FOCUS_ALREADY_ACTIVE"));
        assertThat(activeCount(fixture.user())).isEqualTo(1);
    }

    @Test
    void duplicateActiveJpaInsertMapsToThePublicConflict() {
        Fixture fixture = fixture();
        persist(fixture, FocusSessionStatus.ACTIVE);
        FocusSession duplicate = new FocusSession();
        duplicate.setUser(fixture.user());
        duplicate.setSkill(fixture.skill());
        duplicate.setStatus(FocusSessionStatus.ACTIVE);
        duplicate.setStartedAt(Instant.now());
        duplicate.setTimezoneSnapshot("Europe/Berlin");
        duplicate.setRewardLocalDate(LocalDate.of(2026, 11, 26));

        assertThatThrownBy(() -> sessions.save(duplicate))
                .isInstanceOfSatisfying(DataIntegrityViolationException.class, failure -> {
                    var problem = errors.handleDataIntegrityViolation(failure);
                    assertThat(problem.getStatus()).isEqualTo(409);
                    assertThat(problem.getProperties()).containsEntry("code", "FOCUS_ALREADY_ACTIVE");
                });

        ConstraintViolationException other = mock(ConstraintViolationException.class);
        when(other.getConstraintName()).thenReturn("unrelated_constraint");
        var unrelated = new DataIntegrityViolationException("Unrelated violation", other);
        assertThatThrownBy(() -> errors.handleDataIntegrityViolation(unrelated)).isSameAs(unrelated);
    }

    private ResultActions start(Fixture fixture) throws Exception {
        return start(fixture.user(), fixture.skill().getId());
    }

    private ResultActions start(UserAccount user, UUID skillId) throws Exception {
        return mvc.perform(post(FOCUS_SESSIONS)
                .with(loginAs(user))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"skillId":"%s","note":"Practice note"}
                        """.formatted(skillId)));
    }

    private ResultActions current(Fixture fixture) throws Exception {
        return mvc.perform(get(FOCUS_SESSIONS + "/current").with(loginAs(fixture.user())));
    }

    private ResultActions action(Fixture fixture, UUID id, String operation, String body) throws Exception {
        var request = post(FOCUS_SESSIONS + "/{id}/" + operation, id)
                .with(loginAs(fixture.user())).with(csrf());
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(request);
    }

    private ResultActions modify(Fixture fixture, UUID id, String body) throws Exception {
        return mvc.perform(patch(FOCUS_SESSIONS + "/{id}", id).with(loginAs(fixture.user())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions skillPatch(Fixture fixture, UUID id, String body) throws Exception {
        return mvc.perform(patch("/api/v1/skills/{id}", id).with(loginAs(fixture.user())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions progress(Fixture fixture, String path) throws Exception {
        return mvc.perform(get("/api/v1" + path).with(loginAs(fixture.user()))).andExpect(status().isOk());
    }

    private ResultActions spend(Fixture fixture, String body) throws Exception {
        return mvc.perform(post("/api/v1/rewards/spends").with(loginAs(fixture.user())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private RequestPostProcessor loginAs(UserAccount user) {
        return oidcLogin().idToken(token -> token.claim("sub", user.getGoogleSubject()));
    }

    private SkillGoal addActiveGoal(Fixture fixture) {
        return addGoal(fixture, GoalStatus.ACTIVE);
    }

    private SkillGoal addGoal(Fixture fixture, GoalStatus status) {
        SkillGoal goal = new SkillGoal();
        goal.setSkillNode(fixture.skill());
        goal.setTitle("Practice goal");
        goal.setSuccessCriterion("Practice for five minutes");
        goal.setStatus(status);
        if (status == GoalStatus.ACTIVE) {
            goal.setStartedAt(Instant.now());
        }
        return goals.save(goal);
    }

    private UUID persist(Fixture fixture, FocusSessionStatus status) {
        return persist(fixture, status, Instant.parse("2026-11-25T23:30:00Z"));
    }

    private UUID persist(Fixture fixture, FocusSessionStatus status, Instant startedAt) {
        return transactions.execute(transaction -> {
            FocusSession session = new FocusSession();
            session.user = entityManager.getReference(UserAccount.class, fixture.user().getId());
            session.skill = entityManager.getReference(SkillNode.class, fixture.skill().getId());
            session.status = status;
            session.startedAt = startedAt;
            session.timezoneSnapshot = fixture.user().getTimezone();
            session.rewardLocalDate = session.startedAt.atZone(ZoneId.of(session.timezoneSnapshot)).toLocalDate();
            session.rewardEligibleSnapshot = fixture.skill().getRewardEligible();
            entityManager.persist(session);
            entityManager.flush();
            return (UUID) entityManager.getEntityManagerFactory()
                    .getPersistenceUnitUtil().getIdentifier(session);
        });
    }

    private Fixture fixture() {
        String subject = UUID.randomUUID().toString();
        OidcUser googleUser = mock(OidcUser.class);
        when(googleUser.getSubject()).thenReturn(subject);
        when(googleUser.getEmail()).thenReturn(subject + "@example.com");
        when(googleUser.getEmailVerified()).thenReturn(true);
        UserAccount user = accounts.syncGoogleUser(googleUser);
        user.setTimezone("Europe/Berlin");
        user = users.save(user);

        PersonalPath path = new PersonalPath();
        path.setUser(user);
        path.setName("Skill path");
        path = paths.save(path);

        SkillNode skill = new SkillNode();
        skill.setPath(path);
        skill.setName("Practice");
        skill.setNodeType(NodeType.TRAINABLE);
        skill.setRewardEligible(true);
        skill = skills.save(skill);
        return new Fixture(user, skill);
    }

    private record Fixture(UserAccount user, SkillNode skill) {}
}

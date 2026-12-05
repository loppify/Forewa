package org.rostyslav.forewa.reward;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.rostyslav.forewa.auth.UserAccount.UserAccount;
import org.rostyslav.forewa.auth.UserAccount.UserAccountService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
class RewardPersistenceTest {
    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:latest");

    @Autowired Flyway flyway;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccountService accounts;
    @Autowired RewardDailyAccrualRepository accruals;
    @Autowired RewardTransactionRepository transactions;

    private static final LocalDate DATE = LocalDate.of(2026, 12, 3);

    @Test
    void migrationAppliesAndJpaRoundTripsAccrualWithVersion() {
        assertThat(flyway.info().applied()).extracting(info -> info.getVersion().getVersion()).contains("5");
        UserAccount user = user();
        RewardDailyAccrual saved = accruals.save(new RewardDailyAccrual(user, DATE, 120, 500));
        RewardDailyAccrual loaded = accruals.findByUser_IdAndLocalDate(user.getId(), DATE).orElseThrow();
        assertThat(loaded.getId()).isEqualTo(saved.getId());
        assertThat(loaded.getEligibleMinutes()).isEqualTo(120);
        assertThat(loaded.getEarnedCents()).isEqualTo(500);
        assertThat(loaded.getUpdatedAt()).isNotNull();
        assertThat(loaded.getVersion()).isNotNull();
        loaded.setEligibleMinutes(80);
        loaded.setEarnedCents(400);
        accruals.save(loaded);
        assertThat(accruals.findByUser_IdAndLocalDate(user.getId(), DATE).orElseThrow().getVersion())
                .isGreaterThan(saved.getVersion());
    }

    @Test
    void dailyUniquenessAndRangesAreEnforcedByPostgres() {
        UserAccount first = user();
        UserAccount second = user();
        insertAccrual(first.getId(), DATE, 0, 0);
        insertAccrual(first.getId(), DATE.plusDays(1), 101, 500);
        insertAccrual(second.getId(), DATE, 20, 100);

        assertThatThrownBy(() -> insertAccrual(first.getId(), DATE, 20, 100))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uq_reward_daily_accrual_user_date");
        assertThatThrownBy(() -> insertAccrual(first.getId(), DATE.plusDays(2), -1, 0))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertAccrual(first.getId(), DATE.plusDays(2), 1, -1))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertAccrual(first.getId(), DATE.plusDays(2), 1, 501))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertAccrual(first.getId(), null, 0, 0))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertAccrual(UUID.randomUUID(), DATE, 0, 0))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void signedTransactionsPersistAndBalanceAndHistoryAreOwnerScoped() {
        UserAccount first = user();
        UserAccount second = user();
        assertThat(transactions.sumAmountCentsByUserId(first.getId())).isZero();
        RewardTransaction positive = transactions.save(new RewardTransaction(first,
                RewardTransactionType.FOCUS_EARNING_ADJUSTMENT, 500, DATE, null));
        transactions.save(new RewardTransaction(first, RewardTransactionType.SPEND, -300, null, "Book"));
        transactions.save(new RewardTransaction(first, RewardTransactionType.FOCUS_EARNING_ADJUSTMENT, -400, DATE, null));
        transactions.save(new RewardTransaction(second, RewardTransactionType.FOCUS_EARNING_ADJUSTMENT, 100, DATE, null));

        assertThat(positive.getCreatedAt()).isNotNull();
        assertThat(transactions.sumAmountCentsByUserId(first.getId())).isEqualTo(-200);
        assertThat(transactions.sumAmountCentsByUserId(second.getId())).isEqualTo(100);
        var history = transactions.findByUser_IdOrderByCreatedAtDescIdDesc(first.getId(), PageRequest.of(0, 2));
        assertThat(history).hasSize(2).extracting(RewardTransaction::getAmountCents).containsExactly(-400, -300);
        assertThat(transactions.findByUser_IdOrderByCreatedAtDescIdDesc(first.getId(), PageRequest.of(1, 2)))
                .extracting(RewardTransaction::getAmountCents).containsExactly(500);
    }

    @Test
    void databaseRejectsInvalidLedgerEntries() {
        UUID user = user().getId();
        assertThatThrownBy(() -> insertTransaction(user, "SPEND", 100, null, "Book"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertTransaction(user, "SPEND", 0, null, "Book"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertTransaction(user, "SPEND", -100, null, null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertTransaction(user, "SPEND", -100, null, " \t\n"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertTransaction(user, "FOCUS_EARNING_ADJUSTMENT", 100, null, null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertTransaction(user, "OTHER", 100, DATE, null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertTransaction(user, null, 100, DATE, null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertTransaction(UUID.randomUUID(), "SPEND", -100, null, "Book"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void historyUsesIdAsStableTieBreakerForEqualTimestamps() {
        UserAccount user = user();
        UUID lower = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID higher = UUID.fromString("00000000-0000-0000-0000-000000000002");
        for (UUID id : new UUID[] {lower, higher}) {
            jdbc.update("""
                    INSERT INTO reward_transaction (id,user_id,type,amount_cents,local_date,created_at)
                    VALUES (?,?,'FOCUS_EARNING_ADJUSTMENT',100,?,'2026-12-03T10:00:00Z')
                    """, id, user.getId(), DATE);
        }
        assertThat(transactions.findByUser_IdOrderByCreatedAtDescIdDesc(user.getId(), PageRequest.of(0, 2)))
                .extracting(RewardTransaction::getId).containsExactly(higher, lower);
    }

    private void insertAccrual(UUID userId, LocalDate date, int minutes, int cents) {
        jdbc.update("""
                INSERT INTO reward_daily_accrual (id,user_id,local_date,eligible_minutes,earned_cents,updated_at,version)
                VALUES (?,?,?,?,?,now(),0)
                """, UUID.randomUUID(), userId, date, minutes, cents);
    }

    private void insertTransaction(UUID userId, String type, int amount, LocalDate date, String description) {
        jdbc.update("""
                INSERT INTO reward_transaction (id,user_id,type,amount_cents,local_date,description,created_at)
                VALUES (?,?,?,?,?,?,now())
                """, UUID.randomUUID(), userId, type, amount, date, description);
    }

    private UserAccount user() {
        String subject = UUID.randomUUID().toString();
        OidcUser principal = mock(OidcUser.class);
        when(principal.getSubject()).thenReturn(subject);
        when(principal.getEmail()).thenReturn(subject + "@example.com");
        when(principal.getEmailVerified()).thenReturn(true);
        return accounts.syncGoogleUser(principal);
    }
}

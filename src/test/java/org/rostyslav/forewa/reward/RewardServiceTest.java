package org.rostyslav.forewa.reward;

import org.junit.jupiter.api.Test;
import org.rostyslav.forewa.auth.UserAccount.UserAccount;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RewardServiceTest {
    @Test
    void summaryUsesCurrentTimezoneAtMidnightAndDoesNotCreateRows() {
        var accruals = mock(RewardDailyAccrualRepository.class);
        var ledger = mock(RewardTransactionRepository.class);
        var user = mock(UserAccount.class);
        UUID userId = UUID.randomUUID();
        when(user.getId()).thenReturn(userId);
        when(user.getTimezone()).thenReturn("Europe/Berlin");
        when(accruals.findByUser_IdAndLocalDate(userId, LocalDate.of(2026, 12, 6))).thenReturn(Optional.empty());
        var service = new RewardService(mock(RewardAccrualService.class), accruals, ledger,
                Clock.fixed(Instant.parse("2026-12-05T23:30:00Z"), ZoneOffset.UTC));

        var summary = service.summary(user);
        assertThat(summary.localDate()).isEqualTo(LocalDate.of(2026, 12, 6));
        assertThat(summary.balanceCents()).isZero();
        assertThat(summary.minutesToNextReward()).isEqualTo(20);
        verify(accruals, never()).save(any());
        verify(ledger, never()).save(any());
    }
}

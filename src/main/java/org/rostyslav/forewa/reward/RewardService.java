package org.rostyslav.forewa.reward;

import org.rostyslav.forewa.auth.UserAccount.UserAccount;
import org.rostyslav.forewa.common.error.BadRequest;
import org.rostyslav.forewa.common.error.IllegalTimeZone;
import org.rostyslav.forewa.common.error.InsufficientRewardBalance;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.Clock;
import java.time.ZoneId;
import java.util.List;

@Service
public class RewardService {
    private final RewardAccrualService accrualService;
    private final RewardDailyAccrualRepository accruals;
    private final RewardTransactionRepository transactions;
    private final Clock clock;
    private final RewardCalculator calculator = new RewardCalculator();

    public RewardService(RewardAccrualService accrualService, RewardDailyAccrualRepository accruals,
                         RewardTransactionRepository transactions, Clock clock) {
        this.accrualService = accrualService;
        this.accruals = accruals;
        this.transactions = transactions;
        this.clock = clock;
    }

    @Transactional
    public RewardTransactionResponse spend(UserAccount user, RewardSpendRequest request) {
        int amountCents = request.amountCents().intValueExact();
        UserAccount locked = accrualService.lockUser(user.getId());
        if (transactions.sumAmountCentsByUserId(user.getId()) < amountCents) {
            throw new InsufficientRewardBalance();
        }
        return RewardTransactionResponse.from(transactions.save(new RewardTransaction(locked,
                RewardTransactionType.SPEND, -amountCents, null, request.description().trim())));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public RewardSummary summary(UserAccount user) {
        String timezone = user.getTimezone();
        if (timezone == null || !ZoneId.getAvailableZoneIds().contains(timezone)) {
            throw new IllegalTimeZone("Set a valid timezone to view rewards.");
        }
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(timezone)));
        var accrual = accruals.findByUser_IdAndLocalDate(user.getId(), today);
        int minutes = accrual.map(RewardDailyAccrual::getEligibleMinutes).orElse(0);
        int earned = accrual.map(RewardDailyAccrual::getEarnedCents).orElse(0);
        return new RewardSummary(transactions.sumAmountCentsByUserId(user.getId()), today, minutes, earned,
                RewardCalculator.DAILY_CAP_CENTS, calculator.calculate(minutes).minutesToNextReward());
    }

    @Transactional(readOnly = true)
    public List<RewardTransactionResponse> history(UserAccount user, int page, int size) {
        if (page < 0 || size < 1 || size > 100) throw new BadRequest("Invalid history page");
        return transactions.findByUser_IdOrderByCreatedAtDescIdDesc(user.getId(), PageRequest.of(page, size))
                .stream().map(RewardTransactionResponse::from).toList();
    }
}

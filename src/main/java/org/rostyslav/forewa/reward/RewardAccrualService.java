package org.rostyslav.forewa.reward;

import jakarta.persistence.EntityManager;
import org.rostyslav.forewa.auth.UserAccount.UserAccount;
import org.rostyslav.forewa.auth.UserAccount.UserAccountRepository;
import org.rostyslav.forewa.common.error.ResourceNotFound;
import org.rostyslav.forewa.focus_session.FocusSessionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.UUID;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class RewardAccrualService {
    private final UserAccountRepository users;
    private final FocusSessionRepository sessions;
    private final RewardDailyAccrualRepository accruals;
    private final RewardTransactionRepository transactions;
    private final EntityManager entityManager;
    private final RewardCalculator calculator = new RewardCalculator();

    public RewardAccrualService(UserAccountRepository users, FocusSessionRepository sessions,
                                RewardDailyAccrualRepository accruals, RewardTransactionRepository transactions,
                                EntityManager entityManager) {
        this.users = users;
        this.sessions = sessions;
        this.accruals = accruals;
        this.transactions = transactions;
        this.entityManager = entityManager;
    }

    /** Call after locking the focus row and before changing its credited minutes or status. */
    public UserAccount lockUser(UUID userId) {
        return users.lockForReward(userId).orElseThrow(() -> new ResourceNotFound("Account not found"));
    }

    /** Caller must hold the user's reward lock for the current transaction. */
    public int recalculateLocked(UserAccount user, LocalDate rewardDate) {
        entityManager.flush();
        long minutes = sessions.eligibleMinutesForRewardDay(user.getId(), rewardDate);
        int exactMinutes = Math.toIntExact(minutes);
        int target = calculator.calculate(minutes).earnedCents();
        RewardDailyAccrual accrual = accruals.findByUser_IdAndLocalDate(user.getId(), rewardDate)
                .orElseGet(() -> new RewardDailyAccrual(user, rewardDate, 0, 0));
        int delta = target - accrual.getEarnedCents();
        accrual.setEligibleMinutes(exactMinutes);
        accrual.setEarnedCents(target);
        accruals.save(accrual);
        if (delta != 0) {
            transactions.save(new RewardTransaction(user, RewardTransactionType.FOCUS_EARNING_ADJUSTMENT,
                    delta, rewardDate, null));
        }
        return delta;
    }
}

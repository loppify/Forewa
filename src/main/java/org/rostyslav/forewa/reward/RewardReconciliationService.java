package org.rostyslav.forewa.reward;

import org.rostyslav.forewa.focus_session.FocusSessionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class RewardReconciliationService {
    private final FocusSessionRepository sessions;
    private final RewardAccrualService accruals;
    private final TransactionTemplate transactions;

    public RewardReconciliationService(FocusSessionRepository sessions, RewardAccrualService accruals,
                                       TransactionTemplate transactions) {
        this.sessions = sessions;
        this.accruals = accruals;
        this.transactions = transactions;
    }

    /** Restart-safe: each user is committed independently and recalculated using the shared reward lock. */
    public void reconcileAll() {
        for (var userId : sessions.rewardEligibleUserIds()) {
            transactions.executeWithoutResult(status -> {
                var user = accruals.lockUser(userId);
                for (var date : sessions.rewardEligibleDates(userId)) {
                    accruals.recalculateLocked(user, date);
                }
            });
        }
    }
}

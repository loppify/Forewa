package org.rostyslav.forewa.reward;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record RewardTransactionResponse(UUID id, RewardTransactionType type, int amountCents,
                                        LocalDate localDate, String description, Instant createdAt) {
    static RewardTransactionResponse from(RewardTransaction transaction) {
        return new RewardTransactionResponse(transaction.getId(), transaction.getType(), transaction.getAmountCents(),
                transaction.getLocalDate(), transaction.getDescription(), transaction.getCreatedAt());
    }
}

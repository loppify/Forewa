package org.rostyslav.forewa.reward;

import java.time.LocalDate;

public record RewardSummary(long balanceCents, LocalDate localDate, int eligibleMinutesToday,
                            int earnedCentsToday, int dailyCapCents, Integer minutesToNextReward) {}

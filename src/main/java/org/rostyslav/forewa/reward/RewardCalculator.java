package org.rostyslav.forewa.reward;

/** Calculates daily reward credit from already-confirmed eligible minutes. */
public class RewardCalculator {
    public static final int MINUTES_PER_EURO = 20;
    public static final int CENTS_PER_EURO = 100;
    public static final int DAILY_CAP_CENTS = 500;
    private static final int MAX_EARNED_BLOCKS = DAILY_CAP_CENTS / CENTS_PER_EURO;

    public DailyReward calculate(long eligibleMinutes) {
        if (eligibleMinutes < 0) {
            throw new IllegalArgumentException("Eligible minutes must not be negative");
        }

        long blocks = eligibleMinutes / MINUTES_PER_EURO;
        if (blocks >= MAX_EARNED_BLOCKS) {
            return new DailyReward(DAILY_CAP_CENTS, null);
        }
        int earnedCents = (int) blocks * CENTS_PER_EURO;
        int minutesToNextReward = MINUTES_PER_EURO - (int) (eligibleMinutes % MINUTES_PER_EURO);
        return new DailyReward(earnedCents, minutesToNextReward);
    }

    public record DailyReward(int earnedCents, Integer minutesToNextReward) {}
}

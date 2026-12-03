package org.rostyslav.forewa.progress;

/** Calculates cosmetic character progression from lifetime focused minutes. */
public class CharacterLevelCalculator {
    public static final int MAX_LEVEL = 100;
    public static final long MAX_XP = 600_000;
    private static final double K = 0.05;
    private static final double DENOMINATOR = Math.expm1(K * (MAX_LEVEL - 1));

    public long threshold(int level) {
        if (level < 1 || level > MAX_LEVEL) {
            throw new IllegalArgumentException("Level must be between 1 and 100");
        }
        return Math.round(MAX_XP * Math.expm1(K * (level - 1)) / DENOMINATOR);
    }

    public CharacterProgress calculate(long xp) {
        if (xp < 0) throw new IllegalArgumentException("XP must not be negative");
        if (xp >= MAX_XP) {
            return new CharacterProgress(xp, MAX_LEVEL, MAX_XP, null, 0, 0, 100.0);
        }
        int low = 1;
        int high = MAX_LEVEL;
        while (low < high) {
            int middle = (low + high + 1) / 2;
            if (threshold(middle) <= xp) low = middle;
            else high = middle - 1;
        }
        long current = threshold(low);
        long next = threshold(low + 1);
        long into = xp - current;
        return new CharacterProgress(xp, low, current, next, into, next - xp,
                100.0 * into / (next - current));
    }
}

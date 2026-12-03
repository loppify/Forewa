package org.rostyslav.forewa.progress;

public record CharacterProgress(
        long xp,
        int level,
        long currentThreshold,
        Long nextThreshold,
        long xpIntoLevel,
        long xpNeededToNext,
        double progressPercentage
) {}

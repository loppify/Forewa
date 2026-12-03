package org.rostyslav.forewa.progress;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class CharacterLevelCalculatorTest {
    private final CharacterLevelCalculator calculator = new CharacterLevelCalculator();

    @ParameterizedTest
    @CsvSource({"1, 0", "2, 219", "5, 948", "10, 2433", "20, 6787", "50, 45322",
            "90, 362234", "99, 570529", "100, 600000"})
    void thresholdMatchesReferenceValues(int level, long xp) {
        assertThat(calculator.threshold(level)).isEqualTo(xp);
    }

    @Test
    void thresholdsAndLevelBoundariesIncreaseAcrossTheEntireCurve() {
        for (int level = 2; level <= CharacterLevelCalculator.MAX_LEVEL; level++) {
            long threshold = calculator.threshold(level);
            assertThat(threshold).isGreaterThan(calculator.threshold(level - 1));
            assertThat(calculator.calculate(threshold - 1).level()).isEqualTo(level - 1);
            assertThat(calculator.calculate(threshold).level()).isEqualTo(level);
        }
    }

    @Test
    void progressReportsCurrentAndNextThresholds() {
        CharacterProgress initial = calculator.calculate(0);
        assertThat(initial.level()).isEqualTo(1);
        assertThat(initial.nextThreshold()).isEqualTo(219);
        assertThat(initial.xpNeededToNext()).isEqualTo(219);
        assertThat(initial.progressPercentage()).isZero();

        CharacterProgress progress = calculator.calculate(218);
        assertThat(progress.level()).isEqualTo(1);
        assertThat(progress.currentThreshold()).isZero();
        assertThat(progress.xpIntoLevel()).isEqualTo(218);
        assertThat(progress.xpNeededToNext()).isEqualTo(1);
        assertThat(progress.progressPercentage()).isCloseTo(100.0 * 218 / 219, within(0.00001));

        assertThat(calculator.calculate(219).level()).isEqualTo(2);
        assertThat(calculator.calculate(219).xpIntoLevel()).isZero();
    }

    @Test
    void maximumLevelRetainsUnboundedLifetimeXpAndHasNoNextLevel() {
        for (long xp : new long[] {600_000, 900_000, Long.MAX_VALUE}) {
            CharacterProgress progress = calculator.calculate(xp);
            assertThat(progress.xp()).isEqualTo(xp);
            assertThat(progress.level()).isEqualTo(100);
            assertThat(progress.currentThreshold()).isEqualTo(600_000);
            assertThat(progress.nextThreshold()).isNull();
            assertThat(progress.xpIntoLevel()).isZero();
            assertThat(progress.xpNeededToNext()).isZero();
            assertThat(progress.progressPercentage()).isEqualTo(100.0);
        }
    }

    @Test
    void invalidInputsAreRejected() {
        assertThatThrownBy(() -> calculator.calculate(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> calculator.threshold(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> calculator.threshold(101)).isInstanceOf(IllegalArgumentException.class);
    }
}

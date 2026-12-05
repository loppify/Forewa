package org.rostyslav.forewa.reward;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RewardCalculatorTest {
    private final RewardCalculator calculator = new RewardCalculator();

    @ParameterizedTest
    @CsvSource({
            "0,0,20", "19,0,1", "20,100,20", "39,100,1",
            "40,200,20", "59,200,1", "60,300,20", "79,300,1",
            "80,400,20", "99,400,1"
    })
    void calculatesAllThresholdsBelowTheCap(long minutes, int cents, int toNext) {
        var reward = calculator.calculate(minutes);
        assertThat(reward.earnedCents()).isEqualTo(cents);
        assertThat(reward.minutesToNextReward()).isEqualTo(toNext);
    }

    @ParameterizedTest
    @CsvSource({"100", "101", "1000", "2147483647", "9223372036854775807"})
    void capsLargeInputsWithoutOverflow(long minutes) {
        var reward = calculator.calculate(minutes);
        assertThat(reward.earnedCents()).isEqualTo(500);
        assertThat(reward.minutesToNextReward()).isNull();
    }

    @Test
    void creditedMinutesFromSeparateSessionsAccumulateAcrossThresholds() {
        assertThat(calculator.calculate(12).earnedCents()).isZero();
        assertThat(calculator.calculate(12 + 8).earnedCents()).isEqualTo(100);
        assertThat(calculator.calculate(99).earnedCents()).isEqualTo(400);
        assertThat(calculator.calculate(100).earnedCents()).isEqualTo(500);
        assertThat(calculator.calculate(101).earnedCents()).isEqualTo(500);
    }

    @Test
    void rejectsNegativeEligibleMinutes() {
        assertThatThrownBy(() -> calculator.calculate(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> calculator.calculate(Long.MIN_VALUE)).isInstanceOf(IllegalArgumentException.class);
    }
}

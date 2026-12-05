package org.rostyslav.forewa.reward;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class RewardClockConfig {
    @Bean
    Clock rewardClock() { return Clock.systemUTC(); }
}

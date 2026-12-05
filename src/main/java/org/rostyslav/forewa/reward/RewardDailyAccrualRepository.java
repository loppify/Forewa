package org.rostyslav.forewa.reward;

import org.springframework.data.repository.Repository;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

public interface RewardDailyAccrualRepository extends Repository<RewardDailyAccrual, UUID> {
    RewardDailyAccrual save(RewardDailyAccrual accrual);
    Optional<RewardDailyAccrual> findByUser_IdAndLocalDate(UUID userId, LocalDate localDate);
}

package org.rostyslav.forewa.reward;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface RewardTransactionRepository extends Repository<RewardTransaction, UUID> {
    RewardTransaction save(RewardTransaction transaction);

    List<RewardTransaction> findByUser_IdOrderByCreatedAtDescIdDesc(UUID userId, Pageable pageable);

    @Query("select coalesce(sum(t.amountCents), 0) from RewardTransaction t where t.user.id = :userId")
    long sumAmountCentsByUserId(@Param("userId") UUID userId);
}

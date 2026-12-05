package org.rostyslav.forewa.focus_session;

import jakarta.persistence.LockModeType;
import org.rostyslav.forewa.auth.UserAccount.UserAccount;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.CrudRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.List;
import java.util.UUID;
import java.time.LocalDate;

@Repository
public interface FocusSessionRepository extends CrudRepository<FocusSession, UUID> {

    Optional<FocusSession> findByUserAndStatus(UserAccount user, FocusSessionStatus focusSessionStatus);

    List<FocusSession> findAllByUserAndStatusOrderByStartedAtDesc(UserAccount user, FocusSessionStatus status);

    List<FocusSession> findTop20ByUserAndStatusOrderByStartedAtDesc(UserAccount user, FocusSessionStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<FocusSession> findFocusSessionByUserAndStatus(UserAccount user, FocusSessionStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<FocusSession> findFocusSessionByIdAndUser(UUID sessionId, UserAccount user);

    @Query("select coalesce(sum(f.creditedMinutes), 0) from FocusSession f where f.user.id = :userId and f.status = org.rostyslav.forewa.focus_session.FocusSessionStatus.COMPLETED")
    long characterXp(@Param("userId") UUID userId);

    @Query("select coalesce(sum(f.creditedMinutes), 0) from FocusSession f where f.user.id = :userId and f.skill.id = :skillId and f.status = org.rostyslav.forewa.focus_session.FocusSessionStatus.COMPLETED")
    long skillXp(@Param("userId") UUID userId, @Param("skillId") UUID skillId);

    @Query("select coalesce(sum(f.creditedMinutes), 0) from FocusSession f where f.user.id = :userId and f.skill.path.id = :pathId and f.status = org.rostyslav.forewa.focus_session.FocusSessionStatus.COMPLETED")
    long pathXp(@Param("userId") UUID userId, @Param("pathId") UUID pathId);

    @Query("""
            select coalesce(sum(f.creditedMinutes), 0) from FocusSession f
            where f.user.id = :userId and f.rewardLocalDate = :date
              and f.rewardEligibleSnapshot = true
              and f.status = org.rostyslav.forewa.focus_session.FocusSessionStatus.COMPLETED
            """)
    long eligibleMinutesForRewardDay(@Param("userId") UUID userId, @Param("date") LocalDate date);

    @Query("""
            select distinct f.user.id from FocusSession f
            where f.rewardEligibleSnapshot = true
              and f.status = org.rostyslav.forewa.focus_session.FocusSessionStatus.COMPLETED
            """)
    List<UUID> rewardEligibleUserIds();

    @Query("""
            select distinct f.rewardLocalDate from FocusSession f
            where f.user.id = :userId and f.rewardEligibleSnapshot = true
              and f.status = org.rostyslav.forewa.focus_session.FocusSessionStatus.COMPLETED
            order by f.rewardLocalDate
            """)
    List<LocalDate> rewardEligibleDates(@Param("userId") UUID userId);

    @Query(value = """
            WITH RECURSIVE descendants(id) AS (
                SELECT id FROM skill_nodes WHERE id = :skillId AND path_id = :pathId
                UNION
                SELECT child.id FROM skill_nodes child JOIN descendants parent ON child.parent_id = parent.id
                WHERE child.path_id = :pathId
            )
            SELECT COALESCE(SUM(f.credited_minutes), 0)
            FROM focus_sessions f JOIN skill_nodes skill ON skill.id = f.skill_id
            JOIN descendants d ON d.id = skill.id
            WHERE f.user_id = :userId AND f.status = 'COMPLETED' AND skill.node_type = 'TRAINABLE'
            """, nativeQuery = true)
    long categoryXp(@Param("userId") UUID userId, @Param("pathId") UUID pathId, @Param("skillId") UUID skillId);
}

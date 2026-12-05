package org.rostyslav.forewa.focus_session;

import jakarta.transaction.Transactional;
import org.rostyslav.forewa.auth.UserAccount.UserAccount;
import org.rostyslav.forewa.common.error.*;
import org.rostyslav.forewa.reward.RewardAccrualService;
import org.rostyslav.forewa.skill.NodeType;
import org.rostyslav.forewa.skill.SkillNode;
import org.rostyslav.forewa.skill.SkillRepository;
import org.rostyslav.forewa.skill.goal.GoalRepository;
import org.rostyslav.forewa.skill.goal.GoalStatus;
import org.rostyslav.forewa.skill.goal.SkillGoal;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.List;
import java.util.UUID;

@Service
public class FocusSessionService {
    private final FocusSessionRepository focusSessionRepository;
    private final SkillRepository skillRepository;
    private final GoalRepository goalRepository;
    private final RewardAccrualService rewards;

    public FocusSessionService(FocusSessionRepository focusSessionRepository, SkillRepository skillRepository, GoalRepository goalRepository,
                               RewardAccrualService rewards) {
        this.focusSessionRepository = focusSessionRepository;
        this.skillRepository = skillRepository;
        this.goalRepository = goalRepository;
        this.rewards = rewards;
    }

    @Transactional
    public void createFocusSession(FocusSessionCreate focusSession, UserAccount user) {
        String timezone = user.getTimezone();
        if (timezone == null || !ZoneId.getAvailableZoneIds().contains(timezone)) {
            throw new IllegalTimeZone("Set a valid time zone before starting focus.");
        }
        ZoneId zone = ZoneId.of(timezone);
        Optional<FocusSession> staleSession = focusSessionRepository.findFocusSessionByUserAndStatus(
                user,
                FocusSessionStatus.ACTIVE);
        Instant now = Instant.now();

        if (staleSession.isPresent()) {
            FocusSession currentFocusSession = staleSession.get();
            Duration elapsed = Duration.between(currentFocusSession.getStartedAt(), now);

            if (elapsed.compareTo(Duration.ofHours(10)) > 0) {
                currentFocusSession.setStatus(FocusSessionStatus.REVIEW_REQUIRED);
                currentFocusSession.setStoppedAt(now);
                currentFocusSession.setRawElapsedSeconds(Math.toIntExact(elapsed.toSeconds()));
                focusSessionRepository.save(currentFocusSession);
            } else {
                throw new FocusAlreadyActive(currentFocusSession.getId().toString());
            }
        }

        SkillNode skillNode = skillRepository
                .findSkillNodeByIdAndArchivedAtIsNullAndPath_UserId(
                        focusSession.skillId(),
                        user.getId())
                .orElseThrow(() -> new ResourceNotFound("Skill with id " + focusSession.skillId() + " not found"));

        if (skillNode.getNodeType() != NodeType.TRAINABLE) {
            throw new SkillNotTrainable();
        }
        if (!goalRepository.existsSkillGoalByStatusAndSkillNode_Id(GoalStatus.ACTIVE, skillNode.getId())) {
            throw new ActiveGoalRequired();
        }

        now = Instant.now();
        FocusSession newFocusSession = new FocusSession();
        newFocusSession.setUser(user);
        newFocusSession.setStatus(FocusSessionStatus.ACTIVE);
        newFocusSession.setStartedAt(now);
        newFocusSession.setSkill(skillNode);
        newFocusSession.setTimezoneSnapshot(timezone);
        newFocusSession.setRewardLocalDate(now.atZone(zone).toLocalDate());
        newFocusSession.setRewardEligibleSnapshot(skillNode.getRewardEligible());
        newFocusSession.setNote(focusSession.note());

        staleSession = focusSessionRepository.findByUserAndStatus(
                user,
                FocusSessionStatus.ACTIVE);
        if (staleSession.isPresent()) {
            throw new FocusAlreadyActive(staleSession.get().getId().toString());
        }
        focusSessionRepository.save(newFocusSession);
    }

    @Transactional
    public Optional<FocusSessionResponse> getCurrentFocusSession(UserAccount user) {
        Optional<FocusSession> current = focusSessionRepository
                .findFocusSessionByUserAndStatus(user, FocusSessionStatus.ACTIVE);
        if (current.isEmpty()) return Optional.empty();
        FocusSession activeFocusSession = current.get();
        Instant now = Instant.now();

        Duration elapsed = Duration.between(activeFocusSession.getStartedAt(), now);

        if (elapsed.compareTo(Duration.ofHours(10)) > 0) {
            activeFocusSession.setStatus(FocusSessionStatus.REVIEW_REQUIRED);
            activeFocusSession.setStoppedAt(now);
            activeFocusSession.setRawElapsedSeconds(Math.toIntExact(elapsed.toSeconds()));
            focusSessionRepository.save(activeFocusSession);
        }

        SkillGoal skillGoal = goalRepository.findSkillGoalBySkillNodeAndStatus(
                activeFocusSession.getSkill(),
                GoalStatus.ACTIVE);

        return Optional.of(new FocusSessionResponse(
                activeFocusSession.getId(),
                activeFocusSession.getSkill().getId(),
                activeFocusSession.getSkill().getName(),
                skillGoal == null ? null : new GoalSummary(
                        skillGoal.getId(),
                        skillGoal.getTitle()
                ),
                activeFocusSession.getStatus(),
                activeFocusSession.getStartedAt(),
                activeFocusSession.getNote()
        ));
    }

    @Transactional
    public List<FocusSessionReviewItem> getReviewSessions(UserAccount user) {
        return focusSessionRepository.findAllByUserAndStatusOrderByStartedAtDesc(user, FocusSessionStatus.REVIEW_REQUIRED)
                .stream().map(FocusSessionReviewItem::from).toList();
    }

    @Transactional
    public List<FocusSessionHistoryItem> getRecentCompletedSessions(UserAccount user) {
        return focusSessionRepository.findTop20ByUserAndStatusOrderByStartedAtDesc(user, FocusSessionStatus.COMPLETED)
                .stream().map(FocusSessionHistoryItem::from).toList();
    }

    @Transactional
    public FocusSessionResult finishFocusSession(UUID sessionId, FocusSessionFinish request, UserAccount user) {
        FocusSession focusSession = lockedSession(sessionId, user);
        if (focusSession.getStatus() == FocusSessionStatus.COMPLETED) return FocusSessionResult.from(focusSession);
        if (focusSession.getStatus() == FocusSessionStatus.DISCARDED) throw new FocusNotActive();
        if (focusSession.getStatus() == FocusSessionStatus.REVIEW_REQUIRED) {
            throw new FocusTransitionError("FOCUS_REVIEW_REQUIRED", "Review this focus session before completing it.");
        }
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        Duration elapsed = Duration.between(focusSession.getStartedAt(), now);
        int rawSeconds = Math.toIntExact(elapsed.toSeconds());
        boolean stale = elapsed.compareTo(Duration.ofHours(10)) > 0;
        int confirmed = request.confirmedSeconds() == null ? rawSeconds : request.confirmedSeconds();
        if (!stale) validateDuration(confirmed);
        UserAccount rewardUser = !stale && focusSession.isRewardEligibleSnapshot() ? rewards.lockUser(user.getId()) : null;
        focusSession.setStoppedAt(now);
        focusSession.setRawElapsedSeconds(rawSeconds);
        if (request.note() != null) focusSession.setNote(request.note());
        if (stale) {
            focusSession.setStatus(FocusSessionStatus.REVIEW_REQUIRED);
        } else {
            focusSession.setConfirmedSeconds(confirmed);
            focusSession.setCorrected(request.confirmedSeconds() != null && confirmed != rawSeconds);
            focusSession.setCreditedMinutes(confirmed / 60);
            focusSession.setStatus(FocusSessionStatus.COMPLETED);
        }
        focusSessionRepository.save(focusSession);
        int rewardDelta = rewardUser == null ? 0 : rewards.recalculateLocked(rewardUser, focusSession.getRewardLocalDate());
        return FocusSessionResult.from(focusSession, rewardDelta);
    }

    @Transactional
    public FocusSessionResult reviewFocusSession(UUID sessionId, FocusSessionReview request, UserAccount user) {
        FocusSession session = lockedSession(sessionId, user);
        if (session.getStatus() != FocusSessionStatus.REVIEW_REQUIRED) {
            throw new FocusTransitionError("INVALID_FOCUS_TRANSITION", "Only sessions requiring review can be reviewed.");
        }
        validateDuration(request.confirmedSeconds());
        UserAccount rewardUser = session.isRewardEligibleSnapshot() ? rewards.lockUser(user.getId()) : null;
        session.setConfirmedSeconds(request.confirmedSeconds());
        session.setCreditedMinutes(request.confirmedSeconds() / 60);
        session.setCorrected(true);
        session.setCorrectionNote(request.correctionNote());
        session.setStatus(FocusSessionStatus.COMPLETED);
        int rewardDelta = rewardUser == null ? 0 : rewards.recalculateLocked(rewardUser, session.getRewardLocalDate());
        return FocusSessionResult.from(session, rewardDelta);
    }

    @Transactional
    public FocusSessionResult discardFocusSession(UUID sessionId, UserAccount user) {
        FocusSession session = lockedSession(sessionId, user);
        if (session.getStatus() != FocusSessionStatus.ACTIVE && session.getStatus() != FocusSessionStatus.REVIEW_REQUIRED) {
            throw new FocusTransitionError("INVALID_FOCUS_TRANSITION", "Only active sessions or sessions requiring review can be discarded.");
        }
        if (session.getStatus() == FocusSessionStatus.ACTIVE) {
            Instant now = Instant.now();
            session.setStoppedAt(now);
            session.setRawElapsedSeconds(Math.toIntExact(Duration.between(session.getStartedAt(), now).toSeconds()));
        }
        session.setStatus(FocusSessionStatus.DISCARDED);
        session.setConfirmedSeconds(null);
        session.setCreditedMinutes(0);
        return FocusSessionResult.from(session);
    }

    @Transactional
    public FocusSessionResult modifyCompletedSession(UUID sessionId, FocusSessionModify request, UserAccount user) {
        FocusSession session = lockedSession(sessionId, user);
        int rewardDelta = 0;
        if (session.getStatus() != FocusSessionStatus.COMPLETED) {
            throw new FocusTransitionError("INVALID_FOCUS_TRANSITION", "Only completed sessions can be corrected.");
        }
        if (request.confirmedSecondsProvided()) {
            validateDuration(request.confirmedSeconds());
            if (!request.confirmedSeconds().equals(session.getConfirmedSeconds())) {
                UserAccount rewardUser = session.isRewardEligibleSnapshot() ? rewards.lockUser(user.getId()) : null;
                session.setConfirmedSeconds(request.confirmedSeconds());
                session.setCreditedMinutes(request.confirmedSeconds() / 60);
                session.setCorrected(true);
                if (rewardUser != null) rewardDelta = rewards.recalculateLocked(rewardUser, session.getRewardLocalDate());
            }
        }
        if (request.noteProvided()) session.setNote(request.note());
        if (request.correctionNoteProvided()) session.setCorrectionNote(request.correctionNote());
        return FocusSessionResult.from(session, rewardDelta);
    }

    private FocusSession lockedSession(UUID sessionId, UserAccount user) {
        return focusSessionRepository.findFocusSessionByIdAndUser(sessionId, user)
                .orElseThrow(() -> new ResourceNotFound("Session with id " + sessionId));
    }

    private void validateDuration(Integer seconds) {
        if (seconds == null || seconds < 0 || seconds > 36_000) {
            throw new FocusTransitionError("INVALID_FOCUS_DURATION", "Confirmed duration must be between 0 and 36000 seconds.");
        }
    }
}

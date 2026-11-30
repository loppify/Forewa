package org.rostyslav.forewa.focus_session;

import jakarta.transaction.Transactional;
import org.rostyslav.forewa.auth.UserAccount.UserAccount;
import org.rostyslav.forewa.common.error.ActiveGoalRequired;
import org.rostyslav.forewa.common.error.FocusAlreadyActive;
import org.rostyslav.forewa.common.error.IllegalTimeZone;
import org.rostyslav.forewa.common.error.ResourceNotFound;
import org.rostyslav.forewa.common.error.SkillNotTrainable;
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
import java.util.Optional;
import java.util.UUID;

@Service
public class FocusSessionService {
    private final FocusSessionRepository focusSessionRepository;
    private final SkillRepository skillRepository;
    private final GoalRepository goalRepository;

    public FocusSessionService(FocusSessionRepository focusSessionRepository, SkillRepository skillRepository, GoalRepository goalRepository) {
        this.focusSessionRepository = focusSessionRepository;
        this.skillRepository = skillRepository;
        this.goalRepository = goalRepository;
    }

    @Transactional
    public void createFocusSession(FocusSessionCreate focusSession, UserAccount user) {
        String timezone = user.getTimezone();
        if (timezone == null || !ZoneId.getAvailableZoneIds().contains(timezone)) {
            throw new IllegalTimeZone("Set a valid time zone before starting focus.");
        }
        ZoneId zone = ZoneId.of(timezone);
        Optional<FocusSession> staleSession = focusSessionRepository.findByUserAndStatus(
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

    public FocusSessionResponse getCurrentFocusSession(UserAccount user) {
        FocusSession activeFocusSession = focusSessionRepository
                .findByUserAndStatus(user,
                        FocusSessionStatus.ACTIVE)
                .orElseThrow(ActiveGoalRequired::new);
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

        return new FocusSessionResponse(
                activeFocusSession.getId(),
                activeFocusSession.getSkill().getId(),
                activeFocusSession.getSkill().getName(),
                new GoalSummary(
                        skillGoal.getId(),
                        skillGoal.getTitle()
                ),
                activeFocusSession.getStatus(),
                activeFocusSession.getStartedAt(),
                activeFocusSession.getNote()
        );
    }
}

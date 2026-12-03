package org.rostyslav.forewa.progress;

import org.rostyslav.forewa.auth.UserAccount.UserAccount;
import org.rostyslav.forewa.common.error.ResourceNotFound;
import org.rostyslav.forewa.focus_session.FocusSessionRepository;
import org.rostyslav.forewa.path.PathRepository;
import org.rostyslav.forewa.skill.NodeType;
import org.rostyslav.forewa.skill.SkillNode;
import org.rostyslav.forewa.skill.SkillRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class ProgressService {
    private final FocusSessionRepository sessions;
    private final SkillRepository skills;
    private final PathRepository paths;
    private final CharacterLevelCalculator levels = new CharacterLevelCalculator();

    public ProgressService(FocusSessionRepository sessions, SkillRepository skills, PathRepository paths) {
        this.sessions = sessions;
        this.skills = skills;
        this.paths = paths;
    }

    public CharacterProgress character(UserAccount user) {
        return levels.calculate(sessions.characterXp(user.getId()));
    }

    public SkillProgress skill(UUID id, UserAccount user) {
        SkillNode skill = skills.findSkillNodeByIdAndPath_UserId(id, user.getId())
                .orElseThrow(() -> new ResourceNotFound("Skill not found"));
        long xp = skill.getNodeType() == NodeType.CATEGORY
                ? sessions.categoryXp(user.getId(), skill.getPath().getId(), id)
                : sessions.skillXp(user.getId(), id);
        return new SkillProgress(id, skill.getNodeType(), xp);
    }

    public PathProgress path(UUID id, UserAccount user) {
        paths.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new ResourceNotFound("Path not found"));
        return new PathProgress(id, sessions.pathXp(user.getId(), id));
    }
}

package org.rostyslav.forewa.progress;

import org.rostyslav.forewa.auth.CurrentUser.CurrentUser;
import org.rostyslav.forewa.auth.UserAccount.UserAccount;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import java.util.UUID;

@RestController
public class ProgressController {
    private final ProgressService progress;

    public ProgressController(ProgressService progress) {
        this.progress = progress;
    }

    @GetMapping("/api/v1/progress/character")
    public CharacterProgress character(@CurrentUser UserAccount user) {
        return progress.character(user);
    }

    @GetMapping("/api/v1/skills/{skillId}/progress")
    public SkillProgress skill(@CurrentUser UserAccount user, @PathVariable UUID skillId) {
        return progress.skill(skillId, user);
    }

    @GetMapping("/api/v1/paths/{pathId}/progress")
    public PathProgress path(@CurrentUser UserAccount user, @PathVariable UUID pathId) {
        return progress.path(pathId, user);
    }
}

package org.rostyslav.forewa.progress;

import org.rostyslav.forewa.skill.NodeType;
import java.util.UUID;

public record SkillProgress(UUID skillId, NodeType nodeType, long xp) {}

package org.rostyslav.forewa.skill;

import jakarta.validation.Valid;
import org.rostyslav.forewa.auth.UserAccount.UserAccount;
import org.rostyslav.forewa.common.error.*;
import org.rostyslav.forewa.path.PathRepository;
import org.rostyslav.forewa.path.PersonalPath;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class SkillService {
    private final SkillRepository skillRepository;
    private final PathRepository pathRepository;

    public SkillService(SkillRepository skillRepository, PathRepository pathRepository) {
        this.skillRepository = skillRepository;
        this.pathRepository = pathRepository;
    }

    public SkillNodeResponse createSkill(@Valid SkillNodeCreate skillNodeCreate,
                                         UUID pathId,
                                         UserAccount user) throws ResourceNotFound {
        PersonalPath path = pathRepository.findByIdAndUserId(pathId,
                user.getId()).orElseThrow(() -> new ResourceNotFound("Skill with id " + pathId + " not found"));
        validateRewardEligibility(skillNodeCreate.nodeType(), skillNodeCreate.rewardEligible());
        SkillNode parentSkill = null;
        SkillNode skillNode = new SkillNode();
        if (skillNodeCreate.parentId() != null) {
            parentSkill = skillRepository
                    .findSkillNodeByIdAndPathAndArchivedAtIsNull(
                            skillNodeCreate.parentId(),
                            path)
                    .orElseThrow(() -> new ResourceNotFound(
                            "Skill with id " + skillNodeCreate.parentId() + " not found")
                    );

            if (parentSkill.getNodeType().equals(NodeType.TRAINABLE)) {
                throw new InvalidSkillHierarchy();
            }
            skillNode.setParent(parentSkill);
        }

        skillNode.setPath(path);
        skillNode.setName(skillNodeCreate.name());
        skillNode.setDescription(skillNodeCreate.description());
        if (skillNodeCreate.sortOrder() != null) {
            skillNode.setSortOrder(skillNodeCreate.sortOrder());
        } else if (skillNodeCreate.parentId() != null) {
            skillNode.setSortOrder(
                    skillRepository
                            .findAllByPathAndArchivedAtIsNullAndParent_Id(
                                    path,
                                    skillNodeCreate.parentId()).size()
            );
        } else {
            skillNode.setSortOrder(0);
        }
        skillNode.setNodeType(skillNodeCreate.nodeType());
        if (skillNodeCreate.rewardEligible() != null) {
            skillNode.setRewardEligible(skillNodeCreate.rewardEligible());
        }
        SkillNode savedSkill = skillRepository.save(skillNode);

        return new SkillNodeResponse(
                savedSkill.getId(),
                savedSkill.getPath().getId(),
                savedSkill.getParent() != null ? savedSkill.getParent().getId() : null,
                savedSkill.getNodeType(),
                savedSkill.getName(),
                savedSkill.getDescription(),
                savedSkill.getSortOrder(),
                savedSkill.getRewardEligible()
        );
    }

    public List<SkillNodeResponse> getPathSkills(UUID pathId, UserAccount user) {
        PersonalPath path = pathRepository
                .findByIdAndUserId(pathId, user.getId())
                .orElseThrow(() -> new ResourceNotFound(
                        "Path with id " + pathId + " not found"
                ));
        List<SkillNode> skills = skillRepository.findAllByPathAndArchivedAtIsNull(path);
        List<SkillNodeResponse> responses = new ArrayList<>();
        for (SkillNode skillNode : skills) {
            responses.add(new SkillNodeResponse(
                    skillNode.getId(),
                    skillNode.getPath().getId(),
                    skillNode.getParent() != null ? skillNode.getParent().getId() : null,
                    skillNode.getNodeType(),
                    skillNode.getName(),
                    skillNode.getDescription(),
                    skillNode.getSortOrder(),
                    skillNode.getRewardEligible()
            ));
        }
        return responses;
    }

    public SkillNodeResponse getSkill(UUID skillId, UserAccount user) {
        SkillNode skillNode = skillRepository
                .findSkillNodeByIdAndArchivedAtIsNullAndPath_UserId(skillId, user.getId())
                .orElseThrow(() -> new ResourceNotFound(
                        "Skill with id " + skillId + " not found"
                ));
        return new SkillNodeResponse(
                skillNode.getId(),
                skillNode.getPath().getId(),
                skillNode.getParent() != null ? skillNode.getParent().getId() : null,
                skillNode.getNodeType(),
                skillNode.getName(),
                skillNode.getDescription(),
                skillNode.getSortOrder(),
                skillNode.getRewardEligible()
        );
    }

    public SkillNodeResponse modifySkill(UUID skillId, SkillNodeModify request, UserAccount user) {
        SkillNode skillNode = skillRepository
                .findSkillNodeByIdAndArchivedAtIsNullAndPath_UserId(skillId, user.getId())
                .orElseThrow(() -> new ResourceNotFound(
                        "Skill with id " + skillId + " not found"
                ));

        validateRewardEligibility(skillNode.getNodeType(), request.rewardEligible());

        if (request.parentId() != null) {
            SkillNode skillNodeParent = skillRepository
                    .findSkillNodeByIdAndArchivedAtIsNullAndPath_UserIdAndPath(
                            request.parentId(),
                            user.getId(),
                            skillNode.getPath()).orElseThrow(() -> new ResourceNotFound(
                            "Skill with id " + request.parentId() + " not found"
                    ));
            if (skillNodeParent.getNodeType().equals(NodeType.TRAINABLE)) {
                throw new NodeTypeViolation();
            }
            if (skillNode.getId().equals(skillNodeParent.getId())) {
                throw new NodeHierarchyCycle();
            }
            SkillNode skillNodeParentRecursionCheck = skillNodeParent;
            while (skillNodeParentRecursionCheck != null) {
                if (skillNodeParentRecursionCheck.getId().equals(skillNode.getId())) {
                    throw new NodeHierarchyCycle();
                }
                skillNodeParentRecursionCheck = skillNodeParentRecursionCheck.getParent();
            }
            skillNode.setParent(skillNodeParent);
        }

        if (request.name() != null) {
            skillNode.setName(request.name());

        }
        if (request.description() != null) {
            skillNode.setDescription(request.description());
        }

        if (request.sortOrder() != null) {
            skillNode.setSortOrder(request.sortOrder());
        }
        if (request.rewardEligible() != null) {
            skillNode.setRewardEligible(request.rewardEligible());
        }

        SkillNode updatedSkill = skillRepository.save(skillNode);

        return new SkillNodeResponse(
                updatedSkill.getId(),
                updatedSkill.getPath().getId(),
                updatedSkill.getParent() != null ? updatedSkill.getParent().getId() : null,
                updatedSkill.getNodeType(),
                updatedSkill.getName(),
                updatedSkill.getDescription(),
                updatedSkill.getSortOrder(),
                updatedSkill.getRewardEligible()
        );
    }

    private void validateRewardEligibility(NodeType type, Boolean rewardEligible) {
        if (type == NodeType.CATEGORY && Boolean.TRUE.equals(rewardEligible)) {
            throw new NodeTypeViolation();
        }
    }

    public void archiveSkill(UUID skillId, UserAccount user) {
        SkillNode skillNode = skillRepository
                .findSkillNodeByIdAndArchivedAtIsNullAndPath_UserId(skillId, user.getId())
                .orElseThrow(() -> new ResourceNotFound(
                        "Skill with id " + skillId + " not found"
                ));

        if (skillNode.getNodeType() == NodeType.CATEGORY
                && skillRepository.existsByParent_IdAndArchivedAtIsNull(skillId)) {
            throw new InvalidSkillHierarchy("Archive child skills first before archiving this category.");
        }

        skillNode.setArchivedAt(Instant.now());

        skillRepository.save(skillNode);
    }
}

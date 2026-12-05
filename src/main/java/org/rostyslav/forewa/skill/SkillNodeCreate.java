package org.rostyslav.forewa.skill;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public class SkillNodeCreate {
    @NotBlank @Size(min = 1, max = 120)
    private String name;
    private String description;
    @NotNull
    private NodeType nodeType;
    private UUID parentId;
    private Integer sortOrder;
    private Boolean rewardEligible;

    public String name() { return name; }
    public String description() { return description; }
    public NodeType nodeType() { return nodeType; }
    public UUID parentId() { return parentId; }
    public Integer sortOrder() { return sortOrder; }
    public Boolean rewardEligible() { return rewardEligible; }

    public void setName(String name) { this.name = name; }
    public void setDescription(String description) { this.description = description; }
    public void setNodeType(NodeType nodeType) { this.nodeType = nodeType; }
    public void setParentId(UUID parentId) { this.parentId = parentId; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
    @JsonSetter(nulls = Nulls.FAIL)
    public void setRewardEligible(Boolean rewardEligible) { this.rewardEligible = rewardEligible; }
}

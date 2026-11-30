package org.rostyslav.forewa.focus_session;

import java.time.Instant;
import java.util.UUID;

public record FocusSessionResponse(
        UUID id,
        UUID skillId,
        String skillName,
        GoalSummary goalSummary,
        FocusSessionStatus status,
        Instant startedAt,
        String note
) {
}

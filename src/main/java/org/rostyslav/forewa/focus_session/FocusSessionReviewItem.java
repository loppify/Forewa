package org.rostyslav.forewa.focus_session;

import java.time.Instant;
import java.util.UUID;

public record FocusSessionReviewItem(UUID id, UUID skillId, String skillName, Instant startedAt,
                                     Integer rawElapsedSeconds) {
    static FocusSessionReviewItem from(FocusSession session) {
        return new FocusSessionReviewItem(session.getId(), session.getSkill().getId(),
                session.getSkill().getName(), session.getStartedAt(), session.getRawElapsedSeconds());
    }
}

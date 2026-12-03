package org.rostyslav.forewa.focus_session;

import java.time.Instant;
import java.util.UUID;

public record FocusSessionHistoryItem(UUID id, String skillName, Instant startedAt, Integer confirmedSeconds,
                                      int creditedMinutes, String note, String correctionNote) {
    static FocusSessionHistoryItem from(FocusSession session) {
        return new FocusSessionHistoryItem(session.getId(), session.getSkill().getName(), session.getStartedAt(),
                session.getConfirmedSeconds(), session.getCreditedMinutes(), session.getNote(), session.getCorrectionNote());
    }
}

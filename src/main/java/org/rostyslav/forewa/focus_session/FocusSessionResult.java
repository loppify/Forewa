package org.rostyslav.forewa.focus_session;

import java.time.Instant;
import java.util.UUID;

public record FocusSessionResult(
        UUID id, UUID skillId, FocusSessionStatus status, Instant startedAt, Instant stoppedAt,
        Integer rawElapsedSeconds, Integer confirmedSeconds, int creditedMinutes,
        boolean corrected, String note, String correctionNote) {
    static FocusSessionResult from(FocusSession session) {
        return new FocusSessionResult(session.getId(), session.getSkill().getId(), session.getStatus(),
                session.getStartedAt(), session.getStoppedAt(), session.getRawElapsedSeconds(),
                session.getConfirmedSeconds(), session.getCreditedMinutes(), session.isCorrected(),
                session.getNote(), session.getCorrectionNote());
    }
}

package org.rostyslav.forewa.focus_session;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record FocusSessionCreate(
        @NotNull UUID skillId,
        String note
) {
}

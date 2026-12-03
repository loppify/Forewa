package org.rostyslav.forewa.focus_session;

import jakarta.validation.Valid;
import org.rostyslav.forewa.auth.CurrentUser.CurrentUser;
import org.rostyslav.forewa.auth.UserAccount.UserAccount;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;
import java.util.List;

@RestController()
@RequestMapping("/api/v1/focus-sessions")
public class FocusSessionController {
    private final FocusSessionService focusSessionService;
    public FocusSessionController(FocusSessionService focusSessionService) {
        this.focusSessionService = focusSessionService;
    }

    @PostMapping("")
    public void create(@CurrentUser UserAccount user,
            @Valid @RequestBody FocusSessionCreate focusSession) {
        focusSessionService.createFocusSession(focusSession, user);
    }
    @GetMapping("/current")
    public ResponseEntity<FocusSessionResponse> getCurrentFocusSession(@CurrentUser UserAccount user) {
        return focusSessionService.getCurrentFocusSession(user)
                .map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping("/review-required")
    public List<FocusSessionReviewItem> reviewRequired(@CurrentUser UserAccount user) {
        return focusSessionService.getReviewSessions(user);
    }

    @GetMapping("/recent-completed")
    public List<FocusSessionHistoryItem> recentCompleted(@CurrentUser UserAccount user) {
        return focusSessionService.getRecentCompletedSessions(user);
    }
    @PostMapping("/{id}/finish")
    public FocusSessionResult finish(@CurrentUser UserAccount user,
                       @Valid @RequestBody FocusSessionFinish focusSession,
                       @PathVariable UUID id) {
        return focusSessionService.finishFocusSession(id, focusSession, user);
    }

    @PostMapping("/{id}/review")
    public FocusSessionResult review(@CurrentUser UserAccount user, @PathVariable UUID id,
                                     @RequestBody FocusSessionReview request) {
        return focusSessionService.reviewFocusSession(id, request, user);
    }

    @PostMapping("/{id}/discard")
    public FocusSessionResult discard(@CurrentUser UserAccount user, @PathVariable UUID id) {
        return focusSessionService.discardFocusSession(id, user);
    }

    @PatchMapping("/{id}")
    public FocusSessionResult modify(@CurrentUser UserAccount user, @PathVariable UUID id,
                                     @RequestBody FocusSessionModify request) {
        return focusSessionService.modifyCompletedSession(id, request, user);
    }
}

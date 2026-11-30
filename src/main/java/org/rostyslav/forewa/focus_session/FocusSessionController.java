package org.rostyslav.forewa.focus_session;

import jakarta.validation.Valid;
import org.rostyslav.forewa.auth.CurrentUser.CurrentUser;
import org.rostyslav.forewa.auth.UserAccount.UserAccount;
import org.springframework.web.bind.annotation.*;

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
    public FocusSessionResponse getCurrentFocusSession(@CurrentUser UserAccount user) {
        return focusSessionService.getCurrentFocusSession(user);
    }
}

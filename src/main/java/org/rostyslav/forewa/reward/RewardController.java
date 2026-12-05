package org.rostyslav.forewa.reward;

import jakarta.validation.Valid;
import org.rostyslav.forewa.auth.CurrentUser.CurrentUser;
import org.rostyslav.forewa.auth.UserAccount.UserAccount;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/rewards")
public class RewardController {
    private final RewardService rewards;

    public RewardController(RewardService rewards) { this.rewards = rewards; }

    @GetMapping
    public RewardSummary summary(@CurrentUser UserAccount user) { return rewards.summary(user); }

    @GetMapping("/transactions")
    public List<RewardTransactionResponse> history(@CurrentUser UserAccount user,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return rewards.history(user, page, size);
    }

    @PostMapping("/spends")
    @ResponseStatus(HttpStatus.CREATED)
    public RewardTransactionResponse spend(@CurrentUser UserAccount user, @Valid @RequestBody RewardSpendRequest request) {
        return rewards.spend(user, request);
    }
}

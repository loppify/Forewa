package org.rostyslav.forewa.reward;

import org.rostyslav.forewa.ForewaApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;

/** Operator-invoked maintenance command; no public endpoint or automatic startup execution. */
public final class RewardReconciliationCommand {
    private RewardReconciliationCommand() {}

    public static void main(String[] args) {
        try (var context = new SpringApplicationBuilder(ForewaApplication.class)
                .properties("server.port=0", "spring.main.banner-mode=off").run(args)) {
            context.getBean(RewardReconciliationService.class).reconcileAll();
        }
    }
}

package org.rostyslav.forewa.reward;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.DecimalMax;
import java.math.BigDecimal;

public record RewardSpendRequest(@NotNull @Positive @Digits(integer = 10, fraction = 0)
                                 @DecimalMax("2147483647") BigDecimal amountCents,
                                 @NotBlank @Size(max = 240) String description) {}

package org.rostyslav.forewa.reward;

import jakarta.persistence.*;
import org.hibernate.annotations.UpdateTimestamp;
import org.rostyslav.forewa.auth.UserAccount.UserAccount;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "reward_daily_accrual")
public class RewardDailyAccrual {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private UserAccount user;

    @Column(nullable = false, updatable = false)
    private LocalDate localDate;

    @Column(nullable = false)
    private int eligibleMinutes;

    @Column(nullable = false)
    private int earnedCents;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    @Version
    @Column(nullable = false)
    private Long version;

    protected RewardDailyAccrual() {}

    public RewardDailyAccrual(UserAccount user, LocalDate localDate, int eligibleMinutes, int earnedCents) {
        this.user = user;
        this.localDate = localDate;
        this.eligibleMinutes = eligibleMinutes;
        this.earnedCents = earnedCents;
    }

    public UUID getId() { return id; }
    public UserAccount getUser() { return user; }
    public LocalDate getLocalDate() { return localDate; }
    public int getEligibleMinutes() { return eligibleMinutes; }
    public int getEarnedCents() { return earnedCents; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Long getVersion() { return version; }
    public void setEligibleMinutes(int eligibleMinutes) { this.eligibleMinutes = eligibleMinutes; }
    public void setEarnedCents(int earnedCents) { this.earnedCents = earnedCents; }
}

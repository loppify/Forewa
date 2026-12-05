package org.rostyslav.forewa.reward;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.Immutable;
import org.rostyslav.forewa.auth.UserAccount.UserAccount;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Immutable
@Table(name = "reward_transaction")
public class RewardTransaction {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private UserAccount user;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private RewardTransactionType type;

    @Column(nullable = false, updatable = false)
    private int amountCents;

    @Column(updatable = false)
    private LocalDate localDate;

    @Column(length = 240, updatable = false)
    private String description;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected RewardTransaction() {}

    public RewardTransaction(UserAccount user, RewardTransactionType type, int amountCents,
                             LocalDate localDate, String description) {
        this.user = user;
        this.type = type;
        this.amountCents = amountCents;
        this.localDate = localDate;
        this.description = description;
    }

    public UUID getId() { return id; }
    public UserAccount getUser() { return user; }
    public RewardTransactionType getType() { return type; }
    public int getAmountCents() { return amountCents; }
    public LocalDate getLocalDate() { return localDate; }
    public String getDescription() { return description; }
    public Instant getCreatedAt() { return createdAt; }
}

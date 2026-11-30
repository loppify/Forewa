package org.rostyslav.forewa.focus_session;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.rostyslav.forewa.auth.UserAccount.UserAccount;
import org.rostyslav.forewa.skill.SkillNode;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

@Entity
@Table(name = "focus_sessions")
public class FocusSession {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    UserAccount user;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "skill_id", nullable = false, updatable = false)
    SkillNode skill;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    FocusSessionStatus status;

    @Column(nullable = false, updatable = false)
    Instant startedAt;
    Instant stoppedAt;

    Integer rawElapsedSeconds;
    Integer confirmedSeconds;
    @Column(nullable = false)
    int creditedMinutes = 0;

    @Column(nullable = false, updatable = false)
    boolean rewardEligibleSnapshot;
    @Column(nullable = false, updatable = false)
    LocalDate rewardLocalDate;
    @Column(nullable = false, updatable = false)
    String timezoneSnapshot;

    @Column(columnDefinition = "TEXT")
    String note;
    @Column(nullable = false)
    boolean corrected = false;
    @Column(columnDefinition = "TEXT")
    String correctionNote;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    Instant createdAt;
    @UpdateTimestamp
    @Column(nullable = false)
    Instant updatedAt;
    @Version
    @Column(nullable = false)
    Long version;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UserAccount getUser() {
        return user;
    }

    public void setUser(UserAccount user) {
        this.user = user;
    }

    public SkillNode getSkill() {
        return skill;
    }

    public void setSkill(SkillNode skill) {
        this.skill = skill;
    }

    public FocusSessionStatus getStatus() {
        return status;
    }

    public void setStatus(FocusSessionStatus status) {
        this.status = status;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(Instant startedAt) {
        this.startedAt = startedAt;
    }

    public Instant getStoppedAt() {
        return stoppedAt;
    }

    public void setStoppedAt(Instant stoppedAt) {
        this.stoppedAt = stoppedAt;
    }

    public Integer getRawElapsedSeconds() {
        return rawElapsedSeconds;
    }

    public void setRawElapsedSeconds(Integer rawElapsedSeconds) {
        this.rawElapsedSeconds = rawElapsedSeconds;
    }

    public Integer getConfirmedSeconds() {
        return confirmedSeconds;
    }

    public void setConfirmedSeconds(Integer confirmedSeconds) {
        this.confirmedSeconds = confirmedSeconds;
    }

    public int getCreditedMinutes() {
        return creditedMinutes;
    }

    public void setCreditedMinutes(int creditedMinutes) {
        this.creditedMinutes = creditedMinutes;
    }

    public boolean isRewardEligibleSnapshot() {
        return rewardEligibleSnapshot;
    }

    public void setRewardEligibleSnapshot(boolean rewardEligibleSnapshot) {
        this.rewardEligibleSnapshot = rewardEligibleSnapshot;
    }

    public LocalDate getRewardLocalDate() {
        return rewardLocalDate;
    }

    public void setRewardLocalDate(LocalDate rewardLocalDate) {
        this.rewardLocalDate = rewardLocalDate;
    }

    public String getTimezoneSnapshot() {
        return timezoneSnapshot;
    }

    public void setTimezoneSnapshot(String timezoneSnapshot) {
        this.timezoneSnapshot = timezoneSnapshot;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public boolean isCorrected() {
        return corrected;
    }

    public void setCorrected(boolean corrected) {
        this.corrected = corrected;
    }

    public String getCorrectionNote() {
        return correctionNote;
    }

    public void setCorrectionNote(String correctionNote) {
        this.correctionNote = correctionNote;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }
}

package com.pitchside.backend.entity;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(
        name = "ball_events",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_ball_events_match_seq", columnNames = {"match_id", "seq"})
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BallEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "match_id", nullable = false)
    private Long matchId;

    @Column(name = "seq", nullable = false)
    private Long seq;

    @Column(name = "over_number", nullable = false)
    private String overNumber;

    @Column(nullable = false)
    private int runs;

    @Column(name = "is_wicket", nullable = false)
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean isWicket;

    @Column(name = "extra_type", length = 20)
    private String extraType;

    @Column(length = 500)
    private String commentary;

    @Column(name = "ai_commentary", length = 500)
    private String aiCommentary;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @JsonProperty("isWicket")
    public boolean isWicket() {
        return isWicket;
    }

    @JsonProperty("isWicket")
    public void setWicket(boolean wicket) {
        isWicket = wicket;
    }

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }
}

package com.pitchside.backend.entity;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "matches")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Match {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true, length = 64)
    private String slug;

    @NotBlank(message = "title is required")
    @Column(nullable = false)
    private String title;

    @Column(nullable = false, length = 20)
    private String status;

    @NotBlank(message = "teamA is required")
    @Column(name = "team_a", nullable = false)
    private String teamA;

    @NotBlank(message = "teamB is required")
    @Column(name = "team_b", nullable = false)
    private String teamB;

    @Column(name = "score_a")
    private String scoreA;

    @Column(name = "score_b")
    private String scoreB;

    @Column(name = "overs_a")
    private String oversA;

    @Column(name = "overs_b")
    private String oversB;

    @Builder.Default
    @Column(name = "runs")
    private Integer runs = 0;

    @Builder.Default
    @Column(name = "wickets")
    private Integer wickets = 0;

    @Builder.Default
    @Column(name = "legal_balls")
    private Integer legalBalls = 0;

    @Builder.Default
    @Column(name = "innings")
    private Integer innings = 1;

    @Builder.Default
    @Column(name = "run_rate")
    private Double runRate = 0.0;

    @Builder.Default
    @Column(name = "current_seq", nullable = false)
    private Long currentSeq = 0L;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    protected void onCreate() {
        if (currentSeq == null) {
            currentSeq = 0L;
        }
        if (runs == null) {
            runs = 0;
        }
        if (wickets == null) {
            wickets = 0;
        }
        if (legalBalls == null) {
            legalBalls = 0;
        }
        if (innings == null) {
            innings = 1;
        }
        if (runRate == null) {
            runRate = 0.0;
        }
        if (status == null || status.isBlank()) {
            status = "UPCOMING";
        }
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }
}

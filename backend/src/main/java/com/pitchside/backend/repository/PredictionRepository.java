package com.pitchside.backend.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.pitchside.backend.entity.Prediction;

public interface PredictionRepository extends JpaRepository<Prediction, Long> {

    boolean existsByMatchIdAndUserIdAndInningsAndOverNumber(
            Long matchId, Long userId, int innings, int overNumber
    );

    List<Prediction> findByMatchIdAndInningsAndOverNumberAndScoredFalse(
            Long matchId, int innings, int overNumber
    );

    List<Prediction> findByMatchId(Long matchId);
}

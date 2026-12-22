package com.pitchside.backend.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.pitchside.backend.entity.BallEvent;

public interface BallEventRepository extends JpaRepository<BallEvent, Long> {

    List<BallEvent> findByMatchIdAndSeqGreaterThanOrderBySeqAsc(Long matchId, Long sinceSeq);

    List<BallEvent> findByMatchIdOrderBySeqAsc(Long matchId);

    List<BallEvent> findTop12ByMatchIdOrderBySeqDesc(Long matchId);
}

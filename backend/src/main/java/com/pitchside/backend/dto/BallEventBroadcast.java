package com.pitchside.backend.dto;

import com.pitchside.backend.entity.BallEvent;
import com.pitchside.backend.entity.Match;

public record BallEventBroadcast(
        BallEvent ballEvent,
        Match match
) {
}

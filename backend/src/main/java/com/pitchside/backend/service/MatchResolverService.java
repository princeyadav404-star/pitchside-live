package com.pitchside.backend.service;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.pitchside.backend.entity.Match;
import com.pitchside.backend.repository.MatchRepository;

@Service
@RequiredArgsConstructor
public class MatchResolverService {

    public static final String DEMO_SLUG = "demo";

    private final MatchRepository matchRepository;

    public Match resolveMatch(String idOrSlug) {
        if (idOrSlug == null || idOrSlug.isBlank()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Match not found");
        }
        String key = idOrSlug.trim();
        if (DEMO_SLUG.equalsIgnoreCase(key)) {
            return matchRepository.findBySlug(DEMO_SLUG)
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND, "Demo match not found"));
        }
        Long id = tryParseLong(key);
        if (id != null) {
            return matchRepository.findById(id)
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND, "Match not found: " + key));
        }
        return matchRepository.findBySlug(key)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Match not found: " + key));
    }

    public Match resolveMatchForUpdate(String idOrSlug) {
        if (idOrSlug == null || idOrSlug.isBlank()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Match not found");
        }
        String key = idOrSlug.trim();
        if (DEMO_SLUG.equalsIgnoreCase(key)) {
            return matchRepository.findBySlugForUpdate(DEMO_SLUG)
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND, "Demo match not found"));
        }
        Long id = tryParseLong(key);
        if (id != null) {
            return matchRepository.findByIdForUpdate(id)
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND, "Match not found: " + key));
        }
        return matchRepository.findBySlugForUpdate(key)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Match not found: " + key));
    }

    private static Long tryParseLong(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}

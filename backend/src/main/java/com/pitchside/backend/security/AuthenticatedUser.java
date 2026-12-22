package com.pitchside.backend.security;

import com.pitchside.backend.entity.Role;

public record AuthenticatedUser(
        Long userId,
        String email,
        String name,
        Role role
) {
}

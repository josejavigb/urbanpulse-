package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.auth.JwtTokenService;

public record TokenResponse(String accessToken, String tokenType, long expiresInSeconds) {

    static TokenResponse bearer(String accessToken) {
        return new TokenResponse(accessToken, "Bearer", JwtTokenService.EXPIRATION.toSeconds());
    }
}

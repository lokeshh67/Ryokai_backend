package com.example.ryokai.identity.dto;

import com.example.ryokai.user.dto.UserResponseDTO;

public record JwtResponseDTO(
    String accessToken,
    String refreshToken,
    long expiresIn,
    long refreshExpiresIn,
    UserResponseDTO user
) {}
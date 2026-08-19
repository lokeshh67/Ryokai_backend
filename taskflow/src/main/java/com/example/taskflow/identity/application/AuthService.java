package com.example.taskflow.identity.application;

import java.util.Map;

import com.example.taskflow.identity.dto.RegisterRequestDTO;

public interface AuthService {
    Map<String, String> register(RegisterRequestDTO request, String deviceInfo, String ip);
    String verifyEmail(String token);
    void resendVerification(String email);
}

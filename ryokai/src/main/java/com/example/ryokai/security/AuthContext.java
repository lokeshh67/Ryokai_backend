package com.example.ryokai.security;

import org.springframework.stereotype.Component;
import org.springframework.security.core.userdetails.UserDetails;
import com.example.ryokai.user.domain.User;
import com.example.ryokai.user.application.UserService;

@Component
public class AuthContext {
    private final UserService userService;

    public AuthContext(UserService userService) {
        this.userService = userService;
    }

    public User getCurrentUser(UserDetails userDetails) {
        if (userDetails == null) {
            throw new RuntimeException("Unauthorized: No authenticated user found");
        }
        return userService.getCurrentUser(userDetails.getUsername());
    }
}

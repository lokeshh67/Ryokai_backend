package com.example.taskflow.shared.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Generic single-message API response (rate limits, logout confirmations, etc.).
 * Lives in the shared kernel so feature modules never cross-import each other's
 * DTOs (e.g. identity importing team.dto).
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MessageResponseDTO {
    private String message;
}

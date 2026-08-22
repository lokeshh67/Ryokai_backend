package com.example.ryokai.organization.membership.dto;

import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class CreateExitRequestDTO {
    private String reason;
    private String optionalComments;
}

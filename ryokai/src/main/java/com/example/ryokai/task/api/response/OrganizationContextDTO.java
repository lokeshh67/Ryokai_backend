package com.example.ryokai.task.api.response;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import com.example.ryokai.project.dto.ProjectResponseDTO;
import com.example.ryokai.team.dto.TeamResponseDTO;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrganizationContextDTO {
    private OrgInsightsDTO insights;
    private List<ProjectResponseDTO> projects;
    private List<TeamResponseDTO> teams;
}

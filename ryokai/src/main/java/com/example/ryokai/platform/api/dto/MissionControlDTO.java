package com.example.ryokai.platform.api.dto;

import com.example.ryokai.task.api.response.HeaderDTO;
import com.example.ryokai.task.api.response.DailyBriefDTO;
import com.example.ryokai.task.api.response.FocusPanelDTO;
import com.example.ryokai.task.api.response.SignalStripDTO;
import com.example.ryokai.task.api.response.PersonalContextDTO;
import com.example.ryokai.task.api.response.CrewContextDTO;
import com.example.ryokai.task.api.response.OrganizationContextDTO;
import com.example.ryokai.task.api.response.ExecutionQueueDTO;
import com.example.ryokai.task.api.response.WidgetVisibilityDTO;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MissionControlDTO {
    private String workspaceMode;
    private HeaderDTO header;
    private DailyBriefDTO dailyBrief;
    private FocusPanelDTO focusPanel;
    private SignalStripDTO signalStrip;
    private PersonalContextDTO personalContext;
    private CrewContextDTO crewContext;
    private OrganizationContextDTO organizationContext;
    private ExecutionQueueDTO executionQueue;
    private WidgetVisibilityDTO widgetVisibility;
    private String resumeContext;
}

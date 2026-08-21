package com.example.taskflow.platform.application;

import com.example.taskflow.notification.domain.Notification;
import com.example.taskflow.notification.domain.PriorityTier;
import com.example.taskflow.notification.infrastructure.persistence.NotificationRepository;
import com.example.taskflow.organization.membership.infrastructure.persistence.OrganizationMembershipRepository;
import com.example.taskflow.task.application.execution.ExecutionContext;
import com.example.taskflow.task.application.execution.ExecutionEngineService;
import com.example.taskflow.task.application.query.TaskQueryService;
import com.example.taskflow.task.domain.model.ChecklistItem;
import com.example.taskflow.task.domain.model.Task;
import com.example.taskflow.task.domain.model.TaskStatus;
import com.example.taskflow.task.api.response.*;
import com.example.taskflow.platform.api.dto.MissionControlDTO;
import com.example.taskflow.crew.application.CrewChannelService;
import com.example.taskflow.task.mapper.TaskResponseMapper;
import com.example.taskflow.task.infrastructure.persistence.TaskRepository;
import com.example.taskflow.user.domain.User;
import com.example.taskflow.project.application.ProjectService;
import com.example.taskflow.team.application.TeamService;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;
import java.util.ArrayList;

@Service
@Transactional(readOnly = true)
public class MissionControlService {

    private final ExecutionEngineService executionEngineService;
    private final TaskQueryService taskQueryService;
    private final NotificationRepository notificationRepository;
    private final TaskResponseMapper taskResponseMapper;
    private final ProjectService projectService;
    private final TeamService teamService;
    private final OrganizationMembershipRepository membershipRepository;
    private final TaskRepository taskRepository;
    private final CrewChannelService crewChannelService;

    public MissionControlService(ExecutionEngineService executionEngineService,
                                 TaskQueryService taskQueryService,
                                 NotificationRepository notificationRepository,
                                 TaskResponseMapper taskResponseMapper,
                                 ProjectService projectService,
                                 TeamService teamService,
                                 OrganizationMembershipRepository membershipRepository,
                                 TaskRepository taskRepository,
                                 CrewChannelService crewChannelService) {
        this.executionEngineService = executionEngineService;
        this.taskQueryService = taskQueryService;
        this.notificationRepository = notificationRepository;
        this.taskResponseMapper = taskResponseMapper;
        this.projectService = projectService;
        this.teamService = teamService;
        this.membershipRepository = membershipRepository;
        this.taskRepository = taskRepository;
        this.crewChannelService = crewChannelService;
    }

    public MissionControlDTO getPersonalContext(User user) {
        List<Task> tasks = taskQueryService.getRawTasksForUser(user, "PERSONAL", null, null);
        ExecutionContext context = executionEngineService.getExecutionContext(tasks, List.of(), null);
        
        return MissionControlDTO.builder()
                .workspaceMode("PERSONAL")
                .header(HeaderDTO.builder().eyebrow("Personal Space").title(getGreeting() + ", " + user.getUsername()).subtitle("Your private execution space. Focus on what matters.").build())
                .dailyBrief(buildDailyBrief(user, tasks))
                .focusPanel(buildFocusPanel(context.getFocusRecommendation()))
                .signalStrip(buildSignalStrip(user, "PERSONAL", null, null))
                .personalContext(PersonalContextDTO.builder()
                        .todaySummary("Ready to focus")
                        .waitingSummary("No blockers")
                        .comingNextSummary("Upcoming tasks")
                        .activeTasks(mapTasks(tasks.stream().limit(5).collect(Collectors.toList())))
                        .projects(projectService.getAllProjects(user, "PERSONAL", null, null))
                        .build())
                .executionQueue(ExecutionQueueDTO.builder().tasks(mapTasks(context.getQueueOrdering())).build())
                .widgetVisibility(WidgetVisibilityDTO.builder().showFocusPanel(true).showExecutionQueue(true).showContextRail(true).showDailyBrief(true).build())
                .resumeContext(context.getResumeContext())
                .build();
    }

    public MissionControlDTO getCrewContext(User user, Long crewId) {
        List<Task> tasks = taskQueryService.getRawTasksForUser(user, "CREWS", null, crewId);
        ExecutionContext context = executionEngineService.getExecutionContext(tasks, List.of(), null);
        
        return MissionControlDTO.builder()
                .workspaceMode("CREWS")
                .header(HeaderDTO.builder().eyebrow("Crew Space").title("Crew Dashboard").subtitle("Stay in sync with your crew.").build())
                .focusPanel(buildFocusPanel(context.getFocusRecommendation()))
                .signalStrip(buildSignalStrip(user, "CREWS", null, crewId))
                .crewContext(CrewContextDTO.builder()
                        .activeEmptyStateMessage("Crew is on track. No active tasks.")
                        .activeTasks(mapTasks(tasks.stream().limit(5).collect(Collectors.toList())))
                        .projects(projectService.getAllProjects(user, "CREWS", null, crewId))
                        .channels(crewChannelService.getChannels(crewId, user))
                        .recentActivity(new ArrayList<>())
                        .build())
                .executionQueue(ExecutionQueueDTO.builder().tasks(mapTasks(context.getQueueOrdering())).build())
                .widgetVisibility(WidgetVisibilityDTO.builder().showFocusPanel(true).showExecutionQueue(true).showContextRail(true).showDailyBrief(false).build())
                .resumeContext(context.getResumeContext())
                .build();
    }

    public MissionControlDTO getOrganizationContext(User user, Long orgId) {
        List<Task> tasks = taskQueryService.getRawTasksForUser(user, (Long) null, (Long) null, orgId);
        ExecutionContext context = executionEngineService.getExecutionContext(tasks, List.of(), null);
        
        long membersCount = membershipRepository.countByOrganizationId(orgId);
        long overdueCount = taskRepository.countByOrgIdOverdue(orgId, LocalDate.now(),
                List.of(TaskStatus.COMPLETED, TaskStatus.APPROVED));
        long inReviewCount = taskRepository.countByOrgIdAndCurrentStatusAndArchivedFalse(orgId, TaskStatus.SUBMITTED);

        List<String> insights = new ArrayList<>();
        if (overdueCount > 0) {
            insights.add(overdueCount + (overdueCount == 1 ? " task is overdue" : " tasks are overdue"));
        }
        if (inReviewCount > 0) {
            insights.add(inReviewCount + (inReviewCount == 1 ? " task awaiting review" : " tasks awaiting review"));
        }
        if (insights.isEmpty()) {
            insights.add("All systems operational — no overdue or blocked tasks");
        }
        
        return MissionControlDTO.builder()
                .workspaceMode("ORG")
                .header(HeaderDTO.builder().eyebrow("Organization Space").title("Mission Control").subtitle("Organization-wide execution context.").build())
                .focusPanel(buildFocusPanel(context.getFocusRecommendation()))
                .signalStrip(buildSignalStrip(user, "ORG", orgId, null))
                .organizationContext(OrganizationContextDTO.builder()
                        .insights(OrgInsightsDTO.builder()
                                .narrativeInsights(insights)
                                .membersCount((int) membersCount)
                                .teamsCount(teamService.listOrgTeams(orgId, user).size())
                                .projectsCount(projectService.getAllProjects(user, "ORG", orgId, null).size())
                                .build())
                        .projects(projectService.getAllProjects(user, "ORG", orgId, null))
                        .teams(teamService.listOrgTeams(orgId, user))
                        .build())
                .executionQueue(ExecutionQueueDTO.builder().tasks(mapTasks(context.getQueueOrdering())).build())
                .widgetVisibility(WidgetVisibilityDTO.builder().showFocusPanel(true).showExecutionQueue(true).showContextRail(true).showDailyBrief(false).build())
                .resumeContext(context.getResumeContext())
                .build();
    }

    private String getGreeting() {
        int hour = java.time.LocalTime.now().getHour();
        if (hour < 12) return "Good morning";
        if (hour < 17) return "Good afternoon";
        return "Good evening";
    }

    private DailyBriefDTO buildDailyBrief(User user, List<Task> tasks) {
        long completedCount = tasks.stream()
                .filter(t -> t.getCurrentStatus() != null && t.getCurrentStatus().isTerminal())
                .count();
        return DailyBriefDTO.builder()
                .greeting(getGreeting() + ", " + user.getUsername())
                .focusTasksCount((int) tasks.stream().filter(t -> t.getCurrentStatus() == TaskStatus.IN_PROGRESS).count())
                .remindersCount((int) tasks.stream().filter(t -> t.getDueDate() != null && t.getDueDate().isBefore(LocalDate.now())
                        && t.getCurrentStatus() != null && !t.getCurrentStatus().isTerminal()).count())
                .meetingsCount(0)
                .completionStreak((int) completedCount)
                .streakMessage(completedCount > 0
                        ? completedCount + (completedCount == 1 ? " task completed" : " tasks completed")
                        : "No completions yet — finish a task to start a streak")
                .build();
    }

    private FocusPanelDTO buildFocusPanel(Task task) {
        if (task == null) return null;
        long totalChecklist = task.getChecklists() == null ? 0 : task.getChecklists().size();
        long doneChecklist = task.getChecklists() == null ? 0 : task.getChecklists().stream()
                .filter(c -> Boolean.TRUE.equals(c.getIsCompleted())).count();
        int progress = totalChecklist == 0 ? 0 : (int) (doneChecklist * 100 / totalChecklist);
        String nextChecklistItem = task.getChecklists() == null ? null : task.getChecklists().stream()
                .filter(c -> !Boolean.TRUE.equals(c.getIsCompleted()))
                .map(ChecklistItem::getText)
                .filter(java.util.Objects::nonNull)
                .findFirst().orElse(null);
        String remainingTime = null;
        if (task.getDueDate() != null) {
            long days = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), task.getDueDate());
            remainingTime = days < 0 ? Math.abs(days) + (days == -1 ? " day overdue" : " days overdue")
                    : days == 0 ? "Due today"
                    : days + (days == 1 ? " day left" : " days left");
        }
        return FocusPanelDTO.builder()
                .id(task.getId())
                .title(task.getTitle())
                .status(task.getCurrentStatus() != null ? task.getCurrentStatus().name() : "IN_PROGRESS")
                .progress(progress)
                .remainingTime(remainingTime)
                .dueDate(task.getDueDate())
                .nextChecklistItem(nextChecklistItem)
                .blockers(new ArrayList<>())
                .collaborators(new ArrayList<>())
                .priority(task.getPriority() != null ? task.getPriority().name() : "MEDIUM")
                .estimatedCompletion(task.getDueDate() != null ? task.getDueDate().toString() : null)
                .build();
    }

    private SignalStripDTO buildSignalStrip(User user, String workspaceMode, Long orgId, Long crewId) {
        List<Notification> rawSignals = notificationRepository.findActiveSignalsByWorkspace(user.getId(), PriorityTier.ARCHIVE, workspaceMode, orgId, crewId, PageRequest.of(0, 50)).getContent();
        
        // Backend Aggregation Rule: deterministically group signals
        List<ActionSummaryDTO> summaries = new ArrayList<>();
        if (!rawSignals.isEmpty()) {
            summaries.add(ActionSummaryDTO.builder()
                    .id("actions_req")
                    .type("AGGREGATED")
                    .title(rawSignals.size() + " Actions Required")
                    .message("Review pending signals")
                    .count(rawSignals.size())
                    .build());
        }
        return SignalStripDTO.builder()
                .actions(summaries)
                .totalRequiredActions(rawSignals.size())
                .build();
    }

    private TaskResponseDTO mapTask(Task task) {
        if (task == null) return null;
        return taskResponseMapper.mapToTaskResponseDTO(task);
    }

    private List<TaskResponseDTO> mapTasks(List<Task> tasks) {
        if (tasks == null) return List.of();
        return tasks.stream().map(this::mapTask).collect(Collectors.toList());
    }
}

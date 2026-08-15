package com.example.taskflow.task.domain.strategy;

import com.example.taskflow.task.domain.model.Task;
import com.example.taskflow.task.domain.model.TaskMode;
import com.example.taskflow.task.domain.model.TaskStatus;
import com.example.taskflow.user.domain.User;
import com.example.taskflow.task.api.request.TaskRequestDTO;
import com.example.taskflow.crew.infrastructure.persistence.CrewMemberRepository;
import com.example.taskflow.project.domain.Project;
import com.example.taskflow.project.infrastructure.persistence.ProjectRepository;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.Set;

@Component
public class CrewTaskStrategy implements TaskLifecycleStrategy, TaskScopeBehavior, Claimable {

    private final CrewMemberRepository crewMemberRepository;
    private final ProjectRepository projectRepository;

    public CrewTaskStrategy(CrewMemberRepository crewMemberRepository, ProjectRepository projectRepository) {
        this.crewMemberRepository = crewMemberRepository;
        this.projectRepository = projectRepository;
    }

    @Override
    public TaskMode getSupportedMode() {
        return TaskMode.CREW;
    }

    private boolean isCrewMember(User u, Long crewId) {
        return crewMemberRepository.existsByIdCrewIdAndIdUserId(crewId, u.getId());
    }

    /**
     * Crew model: the project creator and EXPLICIT collaborators act on a
     * project's tasks (claim / work / complete). Other crew members are
     * view-only on the project board. Tasks without a project stay
     * member-actable (plain crew task).
     */
    private boolean canActOnProject(User u, Project p) {
        if (p == null) return false;
        if (p.getCreatedBy() != null && p.getCreatedBy().getId().equals(u.getId())) return true;
        return p.getCollaborators() != null && p.getCollaborators().stream()
                .anyMatch(c -> c.getId().equals(u.getId()));
    }

    private boolean canActOnProjectRequest(User u, TaskRequestDTO request) {
        if (request.getProjectId() == null) return false;
        return projectRepository.findById(request.getProjectId())
                .map(p -> canActOnProject(u, p))
                .orElse(false);
    }



    @Override
    public boolean canCreate(User u, TaskRequestDTO request) {
        if (request.getCrewId() == null) return false;
        if (!isCrewMember(u, request.getCrewId())) return false;
        // Project-scoped crew task: only the project creator / explicit
        // collaborators can create tasks in the project (others view-only).
        if (request.getProjectId() != null) {
            return canActOnProjectRequest(u, request);
        }
        return true;
    }

    @Override
    public boolean canView(User u, Task t) {
        if (t.getCrew() == null) return false;
        return isCrewMember(u, t.getCrew().getId());
    }

    @Override
    public boolean canEdit(User u, Task t) {
        if (t.getCrew() == null) return false;
        if (!isCrewMember(u, t.getCrew().getId())) return false;
        if (t.getProject() != null) {
            return (t.getCreator() != null && t.getCreator().getId().equals(u.getId()))
                    || canActOnProject(u, t.getProject());
        }
        return true;
    }

    @Override
    public boolean canReassign(User u, Task t) {
        return t.getCreator() != null && t.getCreator().getId().equals(u.getId());
    }

    @Override
    public boolean canArchive(User u, Task t) {
        return t.getCreator() != null && t.getCreator().getId().equals(u.getId());
    }

    @Override
    public boolean canEditDependency(User u, Task t) {
        return t.getCreator() != null && t.getCreator().getId().equals(u.getId());
    }

    @Override
    public boolean canDelete(User u, Task t) {
        return t.getCreator() != null && t.getCreator().getId().equals(u.getId());
    }

    @Override
    public boolean validateDependencyLink(Task source, Task target) {
        return target.getMode() == TaskMode.CREW &&
               target.getCrew() != null &&
               source.getCrew() != null &&
               target.getCrew().getId().equals(source.getCrew().getId());
    }

    @Override
    public Set<TaskStatus> allowedTransitions(Task t) {
        return EnumSet.of(TaskStatus.TODO, TaskStatus.IN_PROGRESS, TaskStatus.COMPLETED);
    }

    @Override
    public boolean canClaim(User u, Task t) {
        return canEdit(u, t) && (t.getAssignee() == null || t.getAssignee().getId().equals(u.getId()));
    }

    @Override
    public boolean canComplete(User u, Task t) {
        if (u == null || t.getCrew() == null) return false;
        if (!isCrewMember(u, t.getCrew().getId())) return false;
        if (t.getProject() != null) {
            return (t.getCreator() != null && t.getCreator().getId().equals(u.getId()))
                    || canActOnProject(u, t.getProject());
        }
        return true;
    }

    @Override
    public boolean canRecall(User u, Task t) {
        return u != null && t.getAssignee() != null && t.getAssignee().getId().equals(u.getId());
    }
    
    @Override
    public TaskStatus initialStatus() {
        return TaskStatus.TODO;
    }
    
    @Override
    public boolean canBeReviewed() {
        return false;
    }
    
    @Override
    public boolean canBeSubmitted() {
        return false;
    }
    
    @Override
    public void onComplete(Task t, User u) {
        t.transitionTo(TaskStatus.COMPLETED, u);
    }
}
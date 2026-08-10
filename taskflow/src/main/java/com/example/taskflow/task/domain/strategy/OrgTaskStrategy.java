package com.example.taskflow.task.domain.strategy;

import com.example.taskflow.task.domain.model.Task;
import com.example.taskflow.task.domain.model.TaskMode;
import com.example.taskflow.task.domain.model.TaskStatus;
import com.example.taskflow.user.domain.User;
import com.example.taskflow.task.api.request.TaskRequestDTO;
import com.example.taskflow.security.authorization.engine.AuthorizationEngine;
import com.example.taskflow.security.PermissionCode;
import com.example.taskflow.organization.core.domain.Organization;
import com.example.taskflow.team.infrastructure.persistence.TeamObserverRepository;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

@Component
public class OrgTaskStrategy implements TaskLifecycleStrategy, TaskScopeBehavior, Approvable {

    private final AuthorizationEngine authorizationEngine;
    private final com.example.taskflow.organization.membership.infrastructure.persistence.OrganizationMembershipRepository membershipRepository;
    private final TeamObserverRepository teamObserverRepository;

    public OrgTaskStrategy(AuthorizationEngine authorizationEngine,
                           com.example.taskflow.organization.membership.infrastructure.persistence.OrganizationMembershipRepository membershipRepository,
                           TeamObserverRepository teamObserverRepository) {
        this.authorizationEngine = authorizationEngine;
        this.membershipRepository = membershipRepository;
        this.teamObserverRepository = teamObserverRepository;
    }

    @Override
    public TaskMode getSupportedMode() {
        return TaskMode.ORG;
    }

    @Override
    public boolean canCreate(User u, TaskRequestDTO request) {
        if (u == null) return false;
        // TeamObserver veto: read-only auditor role cannot write.
        if (request != null && request.getTeamId() != null
                && teamObserverRepository.existsByIdTeamIdAndIdUserId(request.getTeamId(), u.getId())) {
            return false;
        }
        Long orgId = request != null ? request.getOrgId() : null;
        if (orgId == null && u != null) {
            var memberships = membershipRepository.findByUserId(u.getId());
            if (!memberships.isEmpty()) {
                orgId = memberships.get(0).getOrganization().getId();
            }
        }
        if (orgId == null) return false;
        Map<String, Object> policyContext = new HashMap<>();
        policyContext.put("isObserver", request != null && request.getTeamId() != null
                && teamObserverRepository.existsByIdTeamIdAndIdUserId(request.getTeamId(), u.getId()));
        return authorizationEngine.authorize(com.example.taskflow.security.authorization.AuthorizationRequest.builder(u, PermissionCode.TASK_CREATE).context(java.util.Map.of("organizationId", orgId)).requiredScope(com.example.taskflow.security.ScopeType.ORGANIZATION).policyContext(policyContext).build()).isGranted();
    }

    private boolean check(User u, Task t, PermissionCode code) {
        if (t.getOrg() == null) return false;
        return authorizationEngine.authorize(com.example.taskflow.security.authorization.AuthorizationRequest.builder(u, code).context(java.util.Map.of("organizationId", t.getOrg().getId())).requiredScope(com.example.taskflow.security.ScopeType.ORGANIZATION).resourceType("TASK").resourceId(t.getId()).policyContext(buildPolicyContext(u, t)).build()).isGranted();
    }

    /**
     * Write gate: applies the TeamObserver veto (read-only auditor role) before
     * delegating to the authorization engine.
     */
    private boolean checkWrite(User u, Task t, PermissionCode code) {
        if (isObserver(u, t)) return false; // TeamObserver veto
        return check(u, t, code);
    }

    @Override
    public boolean canView(User u, Task t) {
        return check(u, t, PermissionCode.TASK_VIEW);
    }

    @Override
    public boolean canReassign(User u, Task t) {
        return checkWrite(u, t, PermissionCode.TASK_REASSIGN);
    }

    @Override
    public boolean canArchive(User u, Task t) {
        return checkWrite(u, t, PermissionCode.TASK_ARCHIVE);
    }

    @Override
    public boolean canEditDependency(User u, Task t) {
        return checkWrite(u, t, PermissionCode.TASK_DEPENDENCY_UPDATE);
    }

    @Override
    public boolean canEdit(User u, Task t) {
        return checkWrite(u, t, PermissionCode.TASK_UPDATE);
    }

    @Override
    public boolean canDelete(User u, Task t) {
        return checkWrite(u, t, PermissionCode.TASK_DELETE);
    }

    @Override
    public boolean validateDependencyLink(Task source, Task target) {
        return target.getMode() == TaskMode.ORG &&
               target.getOrg() != null &&
               source.getOrg() != null &&
               target.getOrg().getId().equals(source.getOrg().getId());
    }

    @Override
    public Set<TaskStatus> allowedTransitions(Task t) {
        // Org workflow: TODO -> IN_PROGRESS -> SUBMITTED -> APPROVED / REJECTED.
        // COMPLETED is not a valid org status (it is Personal/Crew-specific).
        return EnumSet.of(TaskStatus.TODO, TaskStatus.IN_PROGRESS, TaskStatus.SUBMITTED, TaskStatus.APPROVED, TaskStatus.REJECTED);
    }

    @Override
    public boolean canSubmit(User u, Task t) {
        // Only assignee can submit
        if (isObserver(u, t)) return false; // TeamObserver veto
        return t.getAssignee() != null && t.getAssignee().getId().equals(u.getId());
    }

    @Override
    public boolean canApprove(User u, Task t) {
        // Assignee self-approval is strictly forbidden (domain invariant).
        // Task.canBeReviewedBy() enforces the assignee != reviewer rule.
        if (u == null || !t.canBeReviewedBy(u)) {
            return false;
        }
        // Reviewer priority rule (domain invariant): reviewer must strictly outrank
        // the assignee (lower role priority = higher rank). Mirrors the
        // REVIEWER_OUTRANKS_ASSIGNEE policy predicate, which is only active when
        // configured in permission_policies — this keeps the rule enforced even
        // when the DB policy row is absent.
        if (!reviewerOutranksAssignee(u, t)) {
            return false;
        }
        // TeamObserver veto: read-only auditor role cannot write.
        if (isObserver(u, t)) {
            return false;
        }
        return check(u, t, PermissionCode.TASK_APPROVE);
    }

    @Override
    public boolean canReject(User u, Task t) {
        return canApprove(u, t);
    }

    @Override
    public boolean canComplete(User u, Task t) {
        // Org tasks never complete directly — onComplete() routes completion to SUBMITTED for review.
        return false;
    }

    @Override
    public boolean canRecall(User u, Task t) {
        if (isObserver(u, t)) return false; // TeamObserver veto
        return u != null && t.getAssignee() != null && t.getAssignee().getId().equals(u.getId());
    }
    
    @Override
    public TaskStatus initialStatus() {
        return TaskStatus.TODO;
    }
    
    @Override
    public boolean canBeReviewed() {
        return true;
    }
    
    @Override
    public boolean canBeSubmitted() {
        return true;
    }
    
    @Override
    public void onComplete(Task t, User u) {
        t.transitionTo(TaskStatus.SUBMITTED, u);
    }

    /**
     * Populates the policy context consumed by the REVIEWER_OUTRANKS_ASSIGNEE,
     * NOT_SELF, IS_ASSIGNEE, IS_CREATOR, IS_REVIEWER and NOT_OBSERVER predicates
     * (keys match PolicyPredicateRegistry).
     */
    private Map<String, Object> buildPolicyContext(User u, Task t) {
        Map<String, Object> policyContext = new HashMap<>();
        if (t.getAssignee() != null) {
            policyContext.put("targetUserId", t.getAssignee().getId());
            policyContext.put("assigneeId", t.getAssignee().getId());
            policyContext.put("assigneePriority", resolvePriority(t.getAssignee(), t.getOrg()));
        }
        if (t.getCreator() != null) {
            policyContext.put("createdById", t.getCreator().getId());
        }
        if (t.getReviewer() != null) {
            policyContext.put("reviewerId", t.getReviewer().getId());
        }
        if (t.getOrg() != null) {
            policyContext.put("reviewerPriority", resolvePriority(u, t.getOrg()));
        }
        policyContext.put("isObserver", isObserver(u, t));
        return policyContext;
    }

    /**
     * Resolves the user's organization role priority within the task's org
     * (lower number = higher rank). Returns null when no membership or role
     * is present — matching the REVIEWER_OUTRANKS_ASSIGNEE default-pass.
     */
    private Integer resolvePriority(User u, Organization org) {
        if (u == null || org == null) return null;
        return membershipRepository.findByUserIdAndOrganizationId(u.getId(), org.getId())
                .map(m -> m.getOrgRole() != null ? m.getOrgRole().getPriority() : null)
                .orElse(null);
    }

    /**
     * True when the acting user is a read-only TeamObserver on the task's team
     * (NOT_OBSERVER predicate context).
     */
    private boolean isObserver(User u, Task t) {
        if (u == null || t.getTeam() == null) return false;
        return teamObserverRepository.existsByIdTeamIdAndIdUserId(t.getTeam().getId(), u.getId());
    }

    /**
     * Reviewer must have strictly higher priority (lower number) than the
     * assignee — same semantics as the REVIEWER_OUTRANKS_ASSIGNEE predicate:
     * default pass when priorities are unavailable.
     */
    private boolean reviewerOutranksAssignee(User reviewer, Task t) {
        if (t.getOrg() == null || t.getAssignee() == null) return true;
        Integer reviewerPriority = resolvePriority(reviewer, t.getOrg());
        Integer assigneePriority = resolvePriority(t.getAssignee(), t.getOrg());
        if (reviewerPriority == null || assigneePriority == null) return true;
        return reviewerPriority < assigneePriority;
    }
}
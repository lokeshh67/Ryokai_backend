# Permission Model Audit — Personal / Crew / Organization Separation

Date: 2026-08-15 (findings) / 2026-08-15 (fixes applied)
Status: **F1–F5 implemented, backend compiles clean (524 files), frontend updated.**
Scope: Ryokai backend (`taskflow` module) — authorization + scoping of tasks, projects, crews, GitHub, goals.

## 1. Intended model (confirmed in code)

The design intent is exactly the three-tier model:

| Tier | Rule | Enforcement |
|---|---|---|
| **PERSONAL** | No RBAC. Owner-only. Anyone can do anything in their own space. | `WorkspaceTypeResolver` + `MembershipResolverImpl` (PERSONAL case: allow owner, deny if `targetUserId`/`createdById` != caller) |
| **CREW** | Fixed roles only — creator vs member. No permission DB. | `MembershipResolverImpl` (CREW case: crew membership), `CrewService`/`CrewMembershipService`/`CrewChannelService` (`validateCreator` / `validateMembership`) |
| **ORGANIZATION** | Full RBAC pipeline (roles → permissions → scopes → assignments → policies). | `RBACAuthorizerImpl` — **abstains whenever `organizationId` is absent**, so RBAC can never run in personal/crew contexts |

Engine flow (`AuthorizationEngineImpl`): **Membership → Ownership → RBAC → Business Policies**.
Personal/crew requests short-circuit at membership/ownership; RBAC is org-only by construction.

## 2. What is clean (verified)

- **Task lifecycle strategies** (`task/domain/strategy/`):
  - `PersonalTaskStrategy` — creator-only edit/delete/archive/reassign; assignee=creator by rule.
  - `CrewTaskStrategy` — any member creates/edits/completes/claims; creator-only delete/archive/reassign/dependency-edit.
  - `OrgTaskStrategy` — full engine + TeamObserver veto + reviewer-outranks-assignee priority rule.
- **Task list query** (`TaskQueryService.getTasksForUser`): strict per-dimension isolation — default (no params) = personal only; `crewId` → crew only (membership enforced); `orgId` → org only; never mixes.
- **Crew module**: create/update/delete crew, remove member, transfer ownership = creator only; invite/join/message = member; message edit/delete = author; channel delete = creator (`CrewChannelService` L85, L179).
- **GitHub** (`GithubIntegrationController`, `GithubUserAccessService`): per-user connections (Linear model) — repos/PRs/commits gated by the current user's own GitHub identity; `CrewGithubController` explicitly "Org permission rules do NOT apply here".
- **Goals** (`GoalController`/`GoalService`): consistently org-scoped (`/api/v1/organizations/{orgId}/goals`) — org-only, never mixed into personal.
- **RBACAuthorizerImpl** short-circuits for non-org; super-admin bypass restricted to non-org scopes (AC-7).

## 3. Mingle findings (bugs)

### F1 — P0: No-scope project list mixes personal + org + crew (live on the frontend)
`ProjectService.getAllProjects(currentUser)` (default path) merges:
1. all personal projects created by the user,
2. projects where the user is a collaborator,
3. **all org projects** the user's org has (filtered by view).

Frontend `ProjectsPage.jsx` calls `useProjects({ search })` → `GET /api/v1/projects` **without scope/orgId/crewId** → the mixed default. Result: the "personal" projects page shows organizational projects. Tasks got the strict treatment; projects did not (asymmetry).

### F2 — P1: Task creation silently binds to the user's first org membership
`TaskAssignmentServiceImpl.assignTask`: the `!isPersonal && crewId == null` branch does
`membershipRepository.findByUserId(creator.getId()).get(0).getOrganization()` — an org-ish task with no explicit team/org is auto-attached to the creator's *first* membership. Same pattern in `TaskHierarchyValidator.validateOrgOrTeamTask` (`creatorMembership.get(0)`) and `OrgTaskStrategy.canCreate` (`memberships.get(0)`). Works today only because of the one-user-one-org constraint; it is implicit state derivation — one lost `isPersonal` flag and a personal task becomes an org task (and vice-versa on the read side, tasks are strict).

### F3 — P1: `buildFromDto` cannot see `TaskRequestDTO.isPersonal` (reflection bug)
`AuthorizationRequestBuilder.buildFromDto` looks for `getIsPersonal()` via reflection, but `TaskRequestDTO` exposes `isPersonal()` (boolean getter). The lookup always fails → `isPersonal` is always null → workspace type is derived only from `orgId`/`crewId` in the request body.
Impact: `POST /tasks/personal` whose body accidentally contains `orgId` (or `crewId`) is evaluated as an org/crew authorization instead of personal. Currently harmless for clean clients, but it is the exact seam where personal → org leakage starts.

### F4 — P2: Service layer trusts the controller
- `ProjectService.createProject` with `crewId` never verifies crew membership/creator (only the controller's `hasPermission` gates it via the engine).
- `ProjectService.deleteProject` has no ownership check (only the controller `PROJECT_DELETE` gate).
Any future controller/caller that forgets `@PreAuthorize` gets a wide-open path. Defense-in-depth missing.

### F5 — P2: `evaluateNullTarget` resolves the user's org and runs org RBAC
`CustomPermissionEvaluator.evaluateNullTarget`: null target + user belongs to an org → builds an org-context request. No controller currently passes a null target (all use `#request` or ids), so it is latent — but it would **deny** personal creates and can surprise future endpoints. Should be personal-allowed / deny-by-default without a workspace.

## 4. Fix plan — IMPLEMENTED 2026-08-15

1. **F1 — DONE**: no-scope `GET /api/v1/projects` now returns strict personal projects only (created-by + collaborator, `org==null && crew==null && sharedCrews empty`), mirroring `TaskQueryService`. ORG requires `orgId`, CREWS requires `crewId` or `scope=CREWS` (union across the user's crews). `ProjectService.getAllProjects(user)` + `PERSONAL` branch + `CREWS` branch updated; `findProjectsForCrew` unioned with `findByCrewId` (crew-FK projects no longer lost).
   Frontend: `ProjectsPage.jsx` now sends `orgId`/`crewId`/`scope` per workspace mode; the client-side filter remains as a harmless second layer.
2. **F3 — DONE**: `AuthorizationRequestBuilder.buildFromDto` falls back from `getIsPersonal()` to `isPersonal()`, so `TaskRequestDTO.isPersonal` is honored in create-gates.
3. **F2 — DONE**: org task creation is explicit-first — `request.orgId` (membership-validated) wins, then creator membership; throws `orgId or teamId is required` instead of silently creating a scope-less task. Frontend `useCreateTask` sends `orgId` from the active org.
4. **F4 — DONE**: `ProjectService.createProject` (crew path) requires crew membership; `deleteProject(projectId, user)` now takes the actor and checks org RBAC (PROJECT_DELETE) or creator-ownership in the service layer.
5. **F5 — DONE**: `CustomPermissionEvaluator.evaluateNullTarget` is default-deny (no endpoint uses a null target; previously it resolved the user's org and ran org RBAC).

Verification: `mvnw.cmd -DskipTests clean compile` → BUILD SUCCESS (524 sources). Runtime regression checks still pending: org task create, crew project create, project list per mode.

## 6. Post-fix incident: 403 on POST /api/v1/tasks/personal (2026-08-15 14:39)

**Symptom**: `ACCESS_DENIED` 403 on personal task creation (and other creates).
**Root cause**: F3 (pre-fix) — the auth gate could not read `TaskRequestDTO.isPersonal` (`buildFromDto` looked for `getIsPersonal()` but the DTO exposes `isPersonal()`), so `isPersonal` was always treated as false. Meanwhile `TaskForm.jsx` unconditionally sent `orgId: activeOrganization?.id` in every create payload. Result: a "personal" task whose body carried an org id was classified as an **ORGANIZATION** create and sent through the org RBAC pipeline — denied when the user wasn't a member of that org or the role lacked `TASK_CREATE`. Same mechanism hit other creates carrying scope ids.
**Fixes (2026-08-15)**:
- F3 (already applied) now reads `isPersonal()` → `WorkspaceTypeResolver.fromContext` returns PERSONAL before orgId/crewId can flip it.
- `TaskForm.jsx`: `orgId` only sent when NOT personal mode.
- `useTasks.js` PERSONAL branch: strips `orgId`/`teamId`/`crewId` from the payload before POSTing.
- `AuthorizationEngineImpl`: added WARN logging of every engine denial (user, action, workspace type, context, stage reason) so future 403s are debuggable from backend logs.
**Action required**: restart the backend — the instance serving 14:39 traffic runs pre-fix classes.

## 5. Files touched by this audit

`security/authorization/engine/impl/*`, `security/authorization/{CustomPermissionEvaluator, AuthorizationRequestBuilder, WorkspaceTypeResolver, WorkspaceContextResolver}.java`,
`task/domain/strategy/*`, `task/application/{command/TaskAssignmentServiceImpl, query/TaskQueryService, command/TaskLifecycleService}.java`,
`task/domain/validation/TaskHierarchyValidator.java`, `project/application/ProjectService.java`, `project/api/ProjectController.java`, `crew/**`, `goal/**`, `github/**`,
`Ryokai_frontend/src/project/pages/ProjectsPage.jsx`, `Ryokai_frontend/src/task/entities/hooks/useTasks.js`,
`Ryokai_frontend/src/project/features/api/index.js`.

## 8. Crew GitHub federated model + no-GitHub members (2026-08-15)

**Sharing flow (verified)**: `CrewGithubController`/`CrewGithubService` — each member shares their OWN linked repo into a crew project (owner-only, `isRepoOwner`); the owner provisions GitHub collaborator invites via `addCollaborator` under the app installation token — **GitHub itself emails the invitee** (username-based API, so the invitee must have connected their GitHub account first; otherwise `github_invitee_not_connected`).

**No-GitHub crew member (implemented)**: view-everything / act-nothing.
- `GithubIntegrationController`: split `requireRepoAccess` into `requireRepoViewAccess` (mirror + own access OR repo crew-shared into one of the user's crews) and `requireRepoWriteAccess` (own connection required). Read surfaces (contents/file/pulls/commits) use view; write surfaces (writeFile/createBranch/openPullRequest/refresh) use write. Added `CrewRepoShareRepository.findByRepoFullName`.
- `RepositoriesTab.jsx`: crew-shared projects no longer hard-block users without GitHub — view-only banner + Sync/Link/action buttons hidden; FileTree/PRs/commits still render via backend view access.

**Contract mismatch fixed**: `CrewProjectShareModal` sent `defaultAccessLevel`/`accessPermissions` (per-member EDIT/VIEW/ADMIN) that `ProjectRequestDTO` never had (silently dropped by Jackson). Rewritten to send `{ crewId, collaboratorIds }` only — matching the real creator/member crew model.

**Project detail workspace-awareness**: Share/Crew Access button now renders only in PERSONAL mode (backend rejects org-project sharing and double-share); removed the unmapped `organizationId` key from the add-task payload.

Verification: backend BUILD SUCCESS (2026-08-15T21:51:12).

**Permission corrections (2026-08-15T22:30, user feedback)**:
- Crew repo sharing is federated for EVERY member — a regular crew member can share repos they own, unshare their own shares, and invite collaborators on repos they shared. Backend already allowed this; the FRONTEND gate was the bug: `CrewRepoSharingPanel` gated the share picker behind `canManage` (project owner only) and told members "Only the project owner can share". Fixed: picker now shows for any connected member, and `shareable` is pre-filtered to repos the current user administers on GitHub (`permissionsJson.admin === true`) so members never pick repos the backend will reject.
- `ProjectForm` (crew-mode edit): now shows a "Has access" summary (crew chip + current collaborators) and the collaborator picker lists ONLY members without access yet.
- 2026-08-15T22:17 500 on POST repo-invitations: masked GithubException (no global handler) — fixed via GlobalExceptionHandler GithubException mapping (401 with machine code, else 400 with real message). GitHub App needs **Administration: Read and write** repo permission + reinstall for collaborator invites to succeed.

**Crew project tasks — view for all crew members, act only for collaborators (2026-08-15T22:38, user feedback)**:
- Bug: `TaskQueryService` project branch checked creator/org/team only — crew members got `403 UNAUTHORIZED_ACTION` on GET /tasks?projectId (no crew-membership check).
- View: project branch now also passes for member of the project's OWN crew, member of any sharedCrew, or explicit collaborator. Every crew member can read the board.
- Act (create/edit/complete/claim): crew-scoped projects (own crew OR sharedCrews) now require **project creator or explicit collaborator**:
  - `TaskHierarchyValidator.validateProjectForTask`: write-attach access for crew-scoped projects = creator/collaborator only (removed the old shared-crew-membership grant that let any member write).
  - `CrewTaskStrategy`: canCreate/canEdit/canComplete (and canClaim via canEdit) become collaborator/creator-gated when the task has a project; plain crew tasks (no project) stay member-actable. Added ProjectRepository dep.
  - `TaskStateTransitionServiceImpl.claimTask`: project tasks require project creator/collaborator (was raw crew-membership check).
- Frontend: `ProjectDetailPage` derives `canActOnProjectTasks` (creator or explicit collaborator in crew mode); threaded as `canAct` through BoardTab → KanbanBoard → KanbanColumn → KanbanTaskCard (drag enabled only for collaborators) and gates the New Task button.
- Verified: backend BUILD SUCCESS + frontend vite build OK.

## 9. Crew GitHub federated model — sharing panel scoping + collaborator lifecycle (2026-08-15 23:xx)
- **Unlink cascades to crew shares**: ProjectService.unlinkGithubRepo now deletes CrewRepoShare + RepoInvitation rows for the unlinked repo (crew sharing only follows linked repos). CrewRepoShareRepository.deleteByProjectIdAndRepoFullName + RepoInvitationRepository.deleteByProjectIdAndRepoFullName.
- **Unshare permission widened**: CrewGithubService.unshareRepo allows repo owner OR project creator OR super admin (was owner/super-admin only); UI shows Unshare for owner || canManage.
- **Scoped repo metadata**: new GET /api/v1/github/repos/{owner}/{repo} (view-gated) + POST /api/v1/github/repos/{owner}/{repo}/refresh (write-gated; GithubSyncService.syncRepositoryMetadata + GithubClient.getRepository). CrewRepoSharingPanel now fetches metadata ONLY for linked repos (useQueries), share picker admin-set derived from those; "Sync repositories" → "Refresh linked repos" touches only linked repos.
- **ACCEPTED detection (was never set!)**: RepoInvitation.Status.ACCEPTED existed but nothing ever set it. CrewGithubService.listInvitations now verifies PENDING invites via GithubClient.checkCollaborator (GET collaborators/{username} 204/404) and flips to ACCEPTED — "Joined" chip now appears after the invitee accepts on GitHub.
- **Remove collaborator**: new DELETE /api/v1/crew/{crewId}/projects/{projectId}/repo-invitations/{owner}/{repo}/{inviteeUserId} (owner or super admin) -> GithubClient.removeCollaborator (DELETE collaborators/{username}, 404=no-op) + status REMOVED (new enum value). UI: Remove button for owner on ACCEPTED; re-invite possible after removal; ACCEPTED invites can no longer be re-sent (would downgrade to PENDING).

## 10. Public-repo view access for crew/project members (2026-08-15 23:40)
- requireRepoViewAccess now passes any mirror-known PUBLIC repo to any authenticated user - no GitHub connection, no collaborator invite needed to VIEW (GitHub model). Private repos still require own access OR crew-share view.
- Refresh/sync (pulls/commits/PR-detail/single-repo metadata) is now VIEW-gated, not write-gated: sync runs under the app installation token, so a viewer (even without GitHub) keeps the mirror fresh. requireRepoWriteAccess remains on actual mutations (writeFile, createBranch, openPullRequest).
- This kills the repeated 'You don't have access to this repository: srikarthickeyanganapathy/...' toasts for non-GitHub crew members on public repos.
- GithubClient.removeCollaborator lambda fixed to be value-compatible (return token) for withInstallationToken generic inference - full clean compile is the ground truth (incremental compile can mask errors).

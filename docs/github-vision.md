# GitHub Vision & Implementation Spec — Personal / Crew / Organization

Status: living spec · Last updated: 2026-08-14
Owner: Ryokai · Relates to: `com.example.taskflow.github`, `src/github`, `src/project`

## 1. Product model

> **Direction (2026-08-15):** org + permission/RBAC work is **parked**. Active scope =
> **Personal + Crew only**, with a hard rule: **everything is separated by workspace —
> nothing mingles**. Permissions are an org concept; personal/crew access uses simple
> ownership rules (creator / assignee / crew membership / repo owner).

### 1.1 Personal mode (built ~40%, verify against §6)

- GitHub App installation on the user's own account; repos mirrored into
  `repository_connections` via `POST /installations/{id}/sync`.
- Each project can **link** one or more repos (exists: `project_repository_links`)
  and can be **created from** a repo (exists: `CreateFromGithubModal`).
- Target: view code files, edit + commit from inside the workspace, statement-level
  diffs, PR review without leaving the OS, task↔PR linking, realtime webhooks.

### 1.2 Crew mode — federated repo sharing (new)

Crews are groups of independent people sharing **their own** repos. There is no
single account, no global hub.

- Every member keeps their own GitHub connection (per-user OAuth — already built).
- A repo enters a crew project when **its owner** shares it:
  `CrewRepoShare { crewId, projectId, repoFullName, ownerUserId, sharedAt }`.
- **Collaborator provisioning:** when a collaborator is added to a project whose
  repo is shared (or a member joins a shared project), the app invites them on
  GitHub — `PUT /repos/{owner}/{repo}/collaborators/{username}` — executed under
  the **repo owner's** connection. GitHub emails the invitation to the invitee's
  GitHub email automatically. Tracked in `RepoInvitation`.
- "Directly created" repos: the app creates a repo under the **creating member's
  account**; owner = that member; same provisioning flow applies.
- Access rule: a crew member sees a repo iff its owner shared it into a project
  the member can access. No cross-owner leakage.

### 1.3 Organization mode — enterprise integration (new)

Deliberately NOT a personal hub. No "mirror all my repos" behavior.

- **Org-scoped GitHub App installation**, connected once by an org admin:
  `OrganizationGithubConnection { orgId, installationId, accountLogin }` — owned by
  the organization entity, not a user. Admin departure does not kill the connection.
- **Repo onboarding by policy:** admins select repos (checkbox list or auto-onboard
  by topic/convention). No sync-all.
- **RBAC mapping:** GitHub roles (admin/push/pull) ↔ Ryokai org roles
  (admin/member/viewer). One source of truth per org (recommend GitHub = truth for
  membership, Ryokai = truth for crew/project visibility).
- **Governance:** org admins control which repos are visible to which crews and
  projects, read-only vs commit access, and an audit log of code actions.
- **Webhook routing:** events carry `installation_id` → route to the org's repos →
  notify only projects/crews with access.
- Future: SAML SSO, branch-protection readout, IP allowlists, audit export.

## 2. Entities

| Entity | Key fields | Purpose |
|---|---|---|
| `GithubInstallation` (exists) | + `scope` (USER/ORGANIZATION) | App installation on user or org |
| `RepositoryConnection` (exists) | fullName, installation | Mirrored repo |
| `ProjectRepositoryLink` (exists) | projectId, repoFullName | Project ↔ repo link |
| `CrewRepoShare` (new) | crewId, projectId, repoFullName, ownerUserId | Federated share: owner brings repo into crew project |
| `RepoInvitation` (new) | projectId, repoFullName, inviteeUserId, githubInvitationId, status (PENDING/ACCEPTED/FAILED) | GitHub collaborator invite tracking |
| `OrganizationGithubConnection` (new) | orgId, installationId, accountLogin, connectedAt | Org-scoped install, org-owned |

## 3. Endpoints

| Method | Path | Auth | Purpose |
|---|---|---|---|
| PUT | `/projects/{id}/github-repos` | JWT | Link repo (exists — gates fixed, §5.1) |
| DELETE | `/projects/{id}/github-repos/{owner}/{repo}` | JWT | Unlink (exists) |
| GET | `/github/repos` | JWT | Mirror list (+ `access` per repo: OK / NO_ACCESS / NOT_MIRRORED) |
| POST | `/github/connect` | JWT | Personal OAuth start (exists) |
| POST | `/github/installations/{id}/sync` | JWT | Sync mirror (exists) |
| POST | `/github/user/cache/evict` | JWT | Bust `canAccess` cache (after connect/revoke) |
| — | **Crew (new)** | | |
| POST | `/crew/{crewId}/projects/{projectId}/repo-shares` | JWT | Owner shares repo into crew project |
| DELETE | `/crew/{crewId}/projects/{projectId}/repo-shares/{owner}/{repo}` | JWT | Remove share |
| POST | `/projects/{projectId}/repo-invitations` | JWT | Provision GitHub collaborator invite |
| GET | `/projects/{projectId}/repo-invitations` | JWT | Invite status list |
| — | **Org (new)** | | |
| GET/POST | `/orgs/{orgId}/github` | JWT + org admin | Connect org installation |
| GET | `/orgs/{orgId}/github/repos` | JWT + org member | Onboarded repos |
| POST | `/orgs/{orgId}/github/repos/{owner}/{repo}/onboard` | JWT + org admin | Onboard repo by policy |
| POST | `/orgs/{orgId}/github/sync` | JWT + org admin | Sync org-scoped mirror |

## 4. Key flows

### 4.1 Link repo to project (personal) — after gate fixes
1. Repositories tab → picker shows mirror repos with `access` state.
2. Repo must be mirrored (else "Sync repositories" inline CTA triggers
   `/installations/{id}/sync`).
3. `canAccess(user, repo)` must pass; cache evicted on connect/revoke.
4. `PUT /projects/{id}/github-repos` → row in `project_repository_links`.

### 4.2 Provision crew collaborator
1. Project linked/shared into crew; member M added as collaborator (or joins).
2. If M has a Ryokai GitHub connection → username known → app calls
   `PUT /repos/{owner}/{repo}/collaborators/{username}` **under the repo owner's
   token** (owner = `CrewRepoShare.ownerUserId`).
3. GitHub emails M's invite → M accepts → status flips to ACCEPTED (poll
   `GET /repos/{o}/{r}/invitations` or webhook `member` event).
4. If M has no GitHub username → UI prompts "Connect GitHub to auto-invite";
   owner can also copy the GitHub invite link manually.
5. Consent: owner approves each batch of invites acting on their repo.

### 4.3 Create repo inside a crew
1. Member triggers "New repo" → app creates repo under member's account
   (fine-grained `Administration: write` / `repo` scope).
2. `CrewRepoShare` row written; provisioning flow (4.2) applies to collaborators.

### 4.4 Org connect + onboard
1. Org admin: "Connect GitHub organization" → org-scoped install URL.
2. After install → `OrganizationGithubConnection` row; webhook events carry
   installation_id → org route.
3. Admin onboard repos (list / topic auto-onboard).
4. Access = `orgMember(user) && repoOnboarded(org, repo) && rolePermits`.
5. Repos surface in org projects/crews per governance rules.

## 5. Phase plan

| Phase | Scope | Exit criteria |
|---|---|---|
| **P1.1** Link-flow fixes ✅ 2026-08-14 | /repos access metadata, cache eviction, inline sync in picker, connect→auto-sync; 401 classification (reconnect vs SSO vs app-config); discovery/sync separation; creator-ownership gating (org rules only apply to org projects) | Link works from a fresh project without hub round-trip |
| **P1.2** Realtime ✅ 2026-08-15 | Wire STOMP webhook events to frontend | PR/commit events appear live |
| **P1.3** File browser ✅ 2026-08-15 | Contents API read-only tree in dock | Browse repo files in project |
| **P2** Task↔PR ✅ 2026-08-15 (V64 links, workspace-scoped picker, tabs everywhere); edit/commit ✅ backend+frontend 2026-08-15 (file read/write, create branch, open PR + mirror sync) | Branch-per-task, edit/commit via Contents, AI commit messages, statement-level diff | Full personal loop |
| **P3** Crew backend ✅ entities/endpoints 2026-08-15; UI ✅ 2026-08-15 (panel v2: real githubLogin, Radix Select, in-panel sync/connect) | §2 entities + §4.2/4.3 flows + invite UI | Collaborator auto-invite works end-to-end |
| **P4** Org ❌ PARKED (2026-08-15) | §1.3 + §4.4 — deferred until personal + crew are solid | Enterprise connect/onboard/governance |

## 6. Current implementation status (verified 2026-08-14)

| Area | Status |
|---|---|
| Backend github module (installations, mirror, PRs, commits, webhooks, JWT, OAuth) | ✅ built + verified |
| V60 migration | ✅ applied |
| Frontend `/app/github` hub, CreateFromGithubModal, RepositoriesTab | ✅ built |
| Link/unlink project↔repo | ⚠️ built; gated by mirror + canAccess (P1.1 fixes) |
| Realtime to frontend | 🟡 backend only |
| File browser / edit / commit | ❌ |
| Task↔PR linking | ❌ |
| Crew federated sharing + provisioning | ✅ 2026-08-15 (backend V63 + UI panel + per-member githubLogin) |
| Org mode | ❌ parked (2026-08-15) |
| Task↔PR linking | ✅ 2026-08-15 (V64, workspace-scoped picker) |
| Token encryption at rest | 🟡 roadmap |

## 7. Known constraints (design contracts)

- GitHub collaborator invites are **username-based**; GitHub sends the email.
  No email-based invite API; no account creation API.
- Org repos: collaborator API only works for members/outside-collaborators per
  org settings → org repos use team membership / invite-link fallback.
- Invite calls require **admin** on the repo → always run under the repo owner's
  connection.
- Fine-grained permission for collaborator management: **Administration: write**.
- Repo creation on personal accounts: **Administration: write** (fine-grained)
  or `repo` scope (classic token).

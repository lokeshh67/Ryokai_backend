# GitHub App Module (Mini GitHub)

The GitHub App module mirrors pull requests and commits from GitHub into Ryokai,
so review happens inside the workspace — Linear/Jira style. Installations,
repositories, PRs and commits are stored locally; webhooks keep them live.

## Status

- [x] Backend module `com.example.taskflow.github` (domain / app / api / infrastructure)
- [x] DB migration `V60__create_github_tables.sql` (applied to Supabase)
- [x] Webhook endpoint with `X-Hub-Signature-256` HMAC verification
- [x] JWT-protected integration API + frontend page `/app/github`
- [x] Runtime-verified (see Verification)
- [ ] Needs real GitHub App credentials to go live (user action)

## Backend layout

| Layer | Files |
|---|---|
| API | `GithubWebhookController` (public, HMAC), `GithubIntegrationController` (JWT) |
| App | `GithubProperties`, `GithubAppJwtService` (RS256 app JWT), `GithubClient` (RestClient + Caffeine installation-token cache), `GithubSyncService`, `GithubWebhookService`, `GithubMappings`, `GithubException`, `GithubModuleConfig` |
| Domain | `GithubInstallation`, `RepositoryConnection`, `GithubPullRequest`, `GithubCommit`, `GithubWebhookEvent` |
| DTOs | one public record per file under `github/dto` (GithubConfigDTO, InstallationDTO, RepoDTO, PullRequestDTO, CommitDTO, SyncResultDTO, RepoListDTO, PullRequestListDTO, CommitListDTO) |

## Endpoints

Public:
- `POST /api/v1/github/webhook` — verifies `X-Hub-Signature-256` (HMAC-SHA256 over raw body with `app.github.webhook-secret`). Missing headers → 401; bad signature → 401. Delivery-ID idempotency via `github_webhook_events`.

Authenticated (JWT):
- `GET /api/v1/github/config` — `{ appConfigured, installUrl }`
- `GET /api/v1/github/installations`
- `POST /api/v1/github/installations/{id}/sync` — live GitHub sync, returns counts
- `GET /api/v1/github/repos` — mirror list with open/merged PR counts
- `GET /api/v1/github/repos/{owner}/{repo}/pulls?state=&refresh=`
- `GET /api/v1/github/repos/{owner}/{repo}/commits?branch=&refresh=`
- `POST /api/v1/github/repos/{owner}/{repo}/pulls/{number}/refresh`

## Frontend

- `src/github/` — `pages/GithubPage.jsx`, `features/api/github.api.js`, `features/hooks/useGithub.js`, `features/components/{GithubOnboarding,RepoList,PullRequestList,CommitList}.jsx`, `entities/model/querykeys.js`, `index.js`
- Route `/app/github`; sidebar nav "GitHub" under Tools (all workspace modes).
- Real data only — no mock data. States: onboarding (unconfigured / install CTA), skeletons, empty states, error+retry.
- Distinctive touches: per-PR diff bar (+adds / −dels proportional), state chips (open/merged/closed), sync pulse, mono sha/branch chips.

## Configuration (env)

```
GITHUB_APP_ID=
GITHUB_APP_PRIVATE_KEY=            # base64 of the PEM, or:
GITHUB_APP_PRIVATE_KEY_PATH=       # absolute path to the .pem
GITHUB_APP_SLUG=                   # e.g. "ryokai"
GITHUB_WEBHOOK_SECRET=             # used for X-Hub-Signature-256
```

When unset, `/config` returns `appConfigured:false` and the page shows the
onboarding state; webhooks are rejected (401).

## Verification (2026-08-13)

- `mvnw clean compile` → BUILD SUCCESS (whole codebase)
- Boot with `.env` → Tomcat :8080, Flyway applied V60 (tables verified via authenticated queries)
- `GET /github/config` (no token) → 401 INVALID_TOKEN
- `POST /github/webhook` (no headers) → 401 missing_webhook_headers
- `POST /github/webhook` (fake signature) → 401 invalid_signature
- `GET /github/installations|repos` (real JWT) → 200 `[]` — tables live
- `GET /github/repos/acme/demo/pulls` → 400 `{"error":"github_error","message":"Repository not connected: acme/demo"}`
- Frontend: `npm run build` ✓, eslint 0 errors on `src/github`
- OAuth `/config` → `{"google":true,"github":true}` (real credentials active)

## Roadmap (next)

1. Create GitHub App (github.com/settings/apps/new): callback/webhook URL `https://<host>/api/v1/github/webhook`, subscribe to `pull_request`, `push`; fine-grained permissions (pull requests: read, contents: read).
2. Fill env vars above, restart backend, install the app on a test account.
3. Webhook ping → `github_webhook_events` row; open a PR → mirrored + STOMP broadcast via `RealtimeBroadcaster.broadcastGithubEvent` (frontend WS subscription next).
4. Map repo permissions onto `PermissionCode`/RBAC; encrypt stored tokens.
# OAuth Login (Google + GitHub)

OAuth 2.0 authorization-code login for Ryokai. Implemented server-side in the
`identity` module (`com.example.taskflow.identity.oauth`), with two buttons on the
frontend login page. OAuth is deliberately **not** wired into Spring Security's
`oauth2Login` — it reuses the existing JWT pipeline, so the authorization engine,
refresh-token rotation, STOMP interceptor, rate limiting and audit trail behave
exactly as they do for password login.

## Flow

```
Browser ──GET /api/v1/auth/oauth2/{provider}──▶ Backend (issues state, Google also PKCE)
   ◀──────────────302 to provider──────────────
Browser ──────────authorize──────────────▶ Provider
   ◀─────────302 back with ?code&state────────
Browser ──GET /api/v1/auth/oauth2/callback/{provider}──▶ Backend
   Backend: validate+consume state → exchange code → fetch profile
            → find-or-create local user → issue JWT pair (same as /auth/login)
   ◀────────302 to {frontend}/oauth/callback#access_token=...&refresh_token=...────
Browser ──/oauth/callback──▶ Frontend stores tokens, GET /users/me, routes to /app
```

- Tokens travel only in the **URL fragment** (never query params, server logs, or Referer).
- The frontend immediately strips them from the address bar via `history.replaceState`.
- `state` (single-use, 5-min TTL, stored in a Caffeine cache) is the CSRF protection.
- Google uses PKCE (S256); GitHub does not support PKCE on its web flow.

## Setup

### 1. Google Cloud Console

1. Create OAuth Client ID → "Web application".
2. Authorized redirect URI: `http://localhost:8080/api/v1/auth/oauth2/callback/google`
   (production: `https://<backend>/api/v1/auth/oauth2/callback/google`).
3. Copy Client ID + Client Secret.

### 2. GitHub

Two valid options — both use the same endpoints in this code:

- **Classic GitHub OAuth App** (quickest): Settings → Developer settings → OAuth Apps.
  Redirect URI: `http://localhost:8080/api/v1/auth/oauth2/callback/github`.
- **GitHub App (recommended, this is the plan)**: create a GitHub App and use its
  **Client ID / Client Secret** for login (user-to-server flow). Set the same
  callback URL. The upcoming "mini GitHub" module then reuses this login, so you
  never need to build a second auth path. Scopes requested at login:
  `read:user user:email`.

### 3. Environment variables

```bash
# Backend (application.yml reads these)
GOOGLE_CLIENT_ID=...        # empty = Google button hidden
GOOGLE_CLIENT_SECRET=...
GITHUB_CLIENT_ID=...
GITHUB_CLIENT_SECRET=...
BACKEND_BASE_URL=http://localhost:8080   # used to build redirect URIs
FRONTEND_URL=http://localhost:5173       # where the browser lands after login
```

Optional per-provider override of the redirect URI:

```yaml
app:
  oauth:
    google:
      redirect-uri: ${GOOGLE_REDIRECT_URI:}
    github:
      redirect-uri: ${GITHUB_REDIRECT_URI:}
```

### 4. Run

- Frontend: `npm run dev` (Vite proxy not required; the API base URL defaults to
  `http://localhost:8080/api/v1` via `VITE_API_URL`).
- Backend: `mvnw spring-boot:run`. Flyway applies `V59__create_oauth_accounts.sql`.

## Endpoints

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/v1/auth/oauth2/config` | `{"google": true, "github": false}` — frontend hides disabled providers |
| GET | `/api/v1/auth/oauth2/{provider}` | 302 to provider authorization page |
| GET | `/api/v1/auth/oauth2/callback/{provider}` | code exchange; 302 to frontend with JWT fragment or `?error=` |

All three are public (`SecurityConfig` permitAll). `RateLimitFilter` excludes
`/api/v1/auth/oauth2/**`; the callback has its own per-IP bucket (30 per 15 min).

## Account resolution

1. Existing `oauth_accounts` row for (provider, provider_user_id) → that user.
2. Else, provider-verified email matches an existing local user → link the account.
3. Else, create a new user: username from GitHub `login` / Google email prefix
   (numeric suffix on collision), random unusable password, `emailVerified = true`,
   avatar + full name copied from the provider.

Security note: account linking only happens with a **provider-verified** email.

## Current limitations (by design)

- `oauth_accounts.access_token` / `refresh_token` columns exist but are **not
  populated** yet — they are reserved for the GitHub App module (which needs the
  user-to-server refresh token). Encrypted storage must be added in that phase.
- OAuth-only users have no password; "forgot password" will not work for them.
- No account-unlink UI yet (rows can be removed in the DB / future settings page).

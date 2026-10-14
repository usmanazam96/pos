# Frontend implementation status

The executable frontend uses React, strict TypeScript, Vite and TanStack Query. The broader screens in `docs/design/frontend` remain designs, not deployed functionality.

## Installed access slice

- `/app/sign-in` recovers the browser session before CSRF bootstrap, supports sign-in, workspace selection, session rotation and logout.
- A selected business automatically loads `GET /api/v1/access/me` into a read-only current-access summary. Permission codes are displayed from this live response, not inferred from roles or the browser-context snapshot. The summary enables no domain actions or administration routes; every future domain request still needs server authorization.
- Access queries are in-memory and keyed by verified user, business, branch and authorization epoch. Requests use same-origin cookies, no-store and cancellation signals; no credentials, session tokens or permissions are persisted in browser storage.
- Loading/refetching, offline, malformed responses, network failures and authorization failures hide the previous access summary. Reconnect and window focus recheck live access; explicit Refresh access performs a read without rotating or extending the session.
- `401` and identity/epoch mismatch return to fresh sign-in bootstrap; `409` returns to workspace selection; `403` shows workspace denial; other failures show a safe unavailable state with manual retry. Session recovery errors also hide protected content. Session replacement/logout abort requests and purge previous query data; late canceled responses cannot restore the previous workspace.
- New summary text lives in the English locale resource. Full i18next integration, Urdu translations and localization of the existing sign-in screen remain future work.

## Verification

From the project root:

```powershell
npm '--prefix' 'frontend' 'test'
npm '--prefix' 'frontend' 'run' 'build'
```

Component tests cover live/empty permissions, failure statuses, mismatched identity/epoch, malformed data, refresh/network failure, offline reconnect, scope cancellation, workspace selection, rotation, logout and a new operator signing in. Fetch mocks prove UI behavior only, not real cookie/HTTPS deployment or end-to-end browser/backend integration.

## Next boundaries

Domain action/field authorization, protected domain routes, cross-tab invalidation, real-browser accessibility/RTL checks and backend-connected end-to-end tests remain unimplemented. No financial, stock, payroll or settings capability is implied by sign-in or this summary.
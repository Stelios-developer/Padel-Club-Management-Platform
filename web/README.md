# Web application

Responsive Greek interface for members, reception staff and administrators. Native JavaScript modules keep authentication, transport, data lifecycle and rendering separate. Nginx serves production assets; the Node preview server serves the same public asset set.

| Location                                                                            | Responsibility                                                |
| ----------------------------------------------------------------------------------- | ------------------------------------------------------------- |
| `src/index.html`, `src/app.js`, `src/app-config.json`                               | Page shell, startup and public runtime configuration          |
| `src/shell/`                                                                        | Application state, pages, dialogs, events and shared styles   |
| `src/bookings/`, `src/games/`, `src/reception/`, `src/memberships/`, `src/profile/` | Rules and dialogs of each feature                             |
| `src/assistant/`, `src/notifications/`                                              | AI interface and notification presentation                    |
| `src/session/`                                                                      | OIDC/PKCE session                                             |
| `src/server-access/`                                                                | HTTP transport, protected data lifecycle and mutation intents |
| `src/shared/`, `src/assets/`                                                        | Common helpers, visual components and images                  |
| `src/demo/`                                                                         | Isolated browser demo with synthetic data                     |
| `tests/`                                                                            | Node unit tests and public-asset server checks                |
| `browser-tests/`                                                                    | Playwright journeys and accessibility checks                  |
| `tools/`                                                                            | Browser testing support                                       |
| `Dockerfile`, `nginx.conf`, `server.cjs`                                            | Container serving and local preview                           |

## Preview and verify

From the repository root:

```sh
node web/server.cjs
# Open http://localhost:3000 and choose «Δες την επίδειξη».
```

```sh
npm --prefix web ci
npm run test:web
npm run test:browser
```

The demo uses localStorage; real sign-in and bookings require the root Compose stack. Install the Playwright engines before browser tests; see the [browser runbook](../docs/web/BROWSER-ACCESSIBILITY.md).

Publish new runtime modules explicitly in `server.cjs`. The image copies only scripts, styles, the page and the public configuration from `src/`; private reports, tests, credentials and tools stay outside it. [Frontend lifecycle and maintenance](../docs/web/FRONTEND.md) explains the controllers, session guards and asset checks.

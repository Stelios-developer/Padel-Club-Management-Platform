# Code map and extension points

Locate the owner before changing an implementation. [Architecture and invariants](ARCHITECTURE.md), [contribution commands](../../.github/CONTRIBUTING.md) and the [operator catalogue](../../scripts/README.md) cover the surrounding workflow.

## Backend ownership

| Module                              | Responsibility and entry points                                                                                                          |
| ----------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------- |
| `member-service`                    | Identity-linked profiles and activation: `MemberController`, member persistence and migrations                                           |
| `subscription-service`              | Plans, recorded payments and eligibility: `SubscriptionController` and subscription persistence                                          |
| `booking-service`                   | Courts/bookings: `BookingController`, `BookingService`, `BookingRules`, database exclusions                                              |
| `booking-service`                   | Games/invitations/series: `PadelController`, `PadelService`, `PlayerSchedule`; waitlists: `WaitlistService`                              |
| `booking-service`                   | Reception, moves, attendance and history: `ReceptionController`, `ReceptionService`, `BookingAudit`                                      |
| `access-service`                    | Check-in decisions, access controller and its own audit/persistence                                                                      |
| `notification-service`              | Event consumption, deduplication and SMTP: notification consumer/controller, `MailDispatcher`, `EmailCopy`                               |
| `assistant-service`                 | Approved knowledge, typed search, model budget: `AssistantService`, `KnowledgeService`, `AvailabilityService`, `AssistantResilience`     |
| `common`                            | API contracts/clients, caller identity and shared infrastructure: `Models`, clients, `Caller`, `Idempotency`, `club.padel.common.events` |
| `api-gateway`                       | Routing and external JWT validation                                                                                                      |
| `config-server`, `discovery-server` | Configuration and service discovery                                                                                                      |

All modules in this table live under `backend/`; see the [backend catalogue](../../backend/README.md). Source, tests and migrations stay with their owning service in standard Maven trees. Producer contracts live in `src/contract-test`; `backend/contract-tests/` owns consumer verification. Shared code must not import another service's implementation. The root Maven reactor, Docker, Compose and CI use the nested paths.

Services with several features keep one package for each:

| Module                 | Packages                                                                                     |
| ---------------------- | -------------------------------------------------------------------------------------------- |
| `booking-service`      | `schedule`, `courts`, `availability`, `bookings`, `play`, `waitlist`, `reception`, `history` |
| `assistant-service`    | `chat`, `availability`, `knowledge`, `limits`                                                |
| `notification-service` | `inbox`, `delivery`                                                                          |
| `common`               | `clients`, `errors`, `events`, `idempotency`, `security`                                     |

The application class stays in the service's root package. Tests use the package of the code they cover. `ExpectedDownstreamResponse` stays in `club.padel.common` because runtime configuration refers to it by its full name.

For booking changes, follow domain rules and database constraints. For authorization, follow both caller/security and the endpoint. For schema changes, add a migration rather than editing an applied one. [Refactoring invariants](ARCHITECTURE.md#invariants-during-refactoring).

## Browser composition

`web/src/app.js` initializes authentication/configuration. `web/src/shell/application.js` composes state, resources, pages and controllers. The stable `dialogs.js` and `events.js` entry points compose:

```text
web/src/
  shell/               composition, state, pages, events and styles
    application.js     state, resources and application composition
    state.js / view.js state, focus and scroll preservation
    pages.js           page rendering
    dialogs.js         composes the dialogs of every feature
    events.js, events/ navigation, field and form listeners
  bookings/            booking form, slots and price summary
  games/               game rules, roster and invitations
  reception/           schedule, moves and attendance
  memberships/         member subscription management
  profile/             profile and onboarding
  assistant/           AI interface and confirmation handoff
  notifications/       notification presentation
  session/             sign-in and tokens
  server-access/       transport, resource storage and mutation intents
  shared/              visual/dialog primitives and helpers
  demo/                synthetic data for the browser demo
```

Authentication, transport, resource storage and mutation intents remain separate modules. Factories receive dependencies explicitly. The [frontend guide](../web/FRONTEND.md) covers lifecycle guards, asset publication and tests.

## Operator code and policies

CLI entry points, support modules and tests are grouped by feature:

| Directory              | Responsibility                                                                              |
| ---------------------- | ------------------------------------------------------------------------------------------- |
| `scripts/quality/`     | Repository commands, publication paths, source boundaries, browser cycles and Maven reports |
| `scripts/e2e/`         | Full-stack runner, game and reception suites and the real user journey                      |
| `scripts/kubernetes/`  | Local cluster, configuration copies and their policies                                      |
| `scripts/production/`  | Production preparation, deployment and rehearsals                                           |
| `scripts/backup/`      | Backup, restore and their safeguards                                                        |
| `scripts/security/`    | Scanners, vulnerability/SARIF policy and image identity                                     |
| `scripts/release/`     | Release provenance and SBOM verification                                                    |
| `scripts/cloud/`       | Terraform checks, release completeness, digest scope and rollback policy                    |
| `scripts/assistant/`   | Local AI preparation, smoke test and evaluations                                            |
| `scripts/performance/` | Benchmark environment and reports                                                           |
| `scripts/login/`       | Local Keycloak maintenance                                                                  |
| `evals/`               | Evaluation sessions, frozen datasets, graders, model/harness adapters and tests             |

Pure policies do not parse CLI arguments or perform a rollout. CLI wrappers own explicit file/report operations. `npm test` discovers nested policy tests. Workflows and targeted runbook commands refer to the new locations.

## Configuration and evidence

Canonical configuration stays in `backend/config-repo/`, `infra/keycloak/`, `infra/postgres/init.sql` and `web/src/app-config.json`. `infra/k8s/config/` is synchronized output. Cloud/production preparation remains in `infra/` and explicit operator commands; organization does not deploy it.

Historical JSON reports, locked datasets and applied SQL migrations retain their bytes. New evidence receives a dated filename. `.runtime/`, `.tools/`, dependency/build output and private credentials stay outside publication. [Organization verification and path mapping](CODE-ORGANIZATION-2026-10-25.md).

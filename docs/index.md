---
layout: default
title: Calfinity — Project 2 Report
description: Group 21's implementation, design, AI workflow, testing evidence, and release evaluation.
---

# Calfinity — Project 2 Report

**CS 3300 · Group 21 · Release `v2.0` · Report updated December 4, 2026**

Calfinity combines personal and shared calendars, source-calendar recurrence, and
two-way iPhone synchronization. This report explains the released implementation,
the decisions behind it, and the evidence used to evaluate it.

[Open the live application](https://calfinity-frontend-760370691478.us-east1.run.app) ·
[Frontend release](https://github.com/bp4k/calfinity-frontend/releases/tag/v2.0) ·
[Backend release](https://github.com/bp4k/calfinity-backend/releases/tag/v2.0) ·
[Agentic AI Workflow Report](assets/agentic-ai-workflow-report.pdf) ·
[Reproducible measurements](assets/test-evidence.json)

**Evidence boundary.** Code links below are pinned to the release commits:
frontend `7073950` and backend `a8e2427`. The later documentation branch updates
this report without moving either tag. CI results refer to identified runs;
coverage measurements were reproduced on the backend release source on December 4.
The iPhone result is a teammate's reported device test, rather than a Selenium result.

## Contents

Open any diagram to view the full-size SVG. Tables, figures, and code listings
include captions; the report can also be printed from the browser.

1. [Introduction and Background](#1-introduction-and-background)
2. [Software Technologies and Tool Rationale](#2-software-technologies-and-tool-rationale)
3. [Requirements and MMFs](#3-requirements-and-mmfs)
4. [Architecture and Design](#4-architecture-and-design)
5. [Design Patterns](#5-design-patterns)
6. [AI-Assisted Implementation and Agentic Workflow](#6-ai-assisted-implementation-and-agentic-workflow)
7. [Testing Strategy, Execution and AI Tool Analysis](#7-testing-strategy-execution-and-ai-tool-analysis)
8. [Deployment and Delivery](#8-deployment-and-delivery)
9. [Challenges and Innovations](#9-challenges-and-innovations)
10. [Project Outcomes and Evaluation](#10-project-outcomes-and-evaluation)
11. [Future Directions](#11-future-directions)
12. [Team Contributions and Professional Presentation](#12-team-contributions-and-professional-presentation)

## 1. Introduction and Background

### Objectives, users, and significance

Calfinity is a web calendar for people who organize both individual schedules and
group activities. Its target users include students coordinating meetings and
communities tracking cultural events whose dates follow the Hijri or Malayalam
calendar. The central problem is that translating a culturally meaningful date
into a Gregorian date once does not preserve the rule needed to schedule the next
occurrence. A monthly source-calendar event cannot reliably be represented by
adding Gregorian months to its first converted date.

The project's objectives were to provide persistent personal calendars; shared
calendars with explicit access roles; editable timed and all-day events; bounded
recurrence; source-preserving Hijri and Malayalam events; and synchronization with
a mobile calendar through CalDAV. These six selected minimal marketable features
(MMFs) define the release scope. Login, validation, deployment, recovery, and testing
support those features. An AI scheduling assistant and Google Calendar API integration
appeared in early brainstorming but were outside the selected six-MMF delivery.

The result is useful because the same event can retain its original cultural date,
appear at the correct Gregorian time in the web calendar, and reach an existing
iPhone calendar. Shared-calendar users work against the same persisted event model
instead of exchanging copies that drift apart. The project also provides a practical
software-engineering exercise: authentication, data integrity, permission checks,
calendar arithmetic, and an external protocol must agree across independent layers.

### Scope and project management

The team coordinated online and in person, divided work by feature and component,
and integrated changes through the two repositories. GitHub PRs supplied a concrete
review unit: a proposed behavior, changed files, validation, and a merge decision.
The history shows successive delivery stages—initial authentication and deployment,
calendar and membership APIs, event CRUD, recurrence, synchronization, then UI and
release verification. These stages describe the observed work sequence; the team
does not claim a formally timed Scrum cadence or a meeting frequency that was not recorded.

Backend and frontend work were separated where an API contract allowed parallel
implementation. Small paired PRs delivered event creation, editing, and deletion
before recurrence was added. This reduced the amount of code a reviewer had to
understand at once, while requiring explicit coordination about backend-first
deployment. Feature branches and PRs were the intended integration process. An
early direct-to-main mistake prompted a correction and stronger attention to branch
selection; configuring protection and enforcing it are separate from merely
writing a branching convention.

Scope decisions were made against the MMF sheet rather than every suggested task.
For example, work on provider-specific Google synchronization was deferred in
favor of the required CalDAV path. The implementation switched the proposed document
database to PostgreSQL/Cloud SQL, and the task assignment explicitly acknowledged
the corresponding change to JPA repositories. Requirements, source control, tests,
and release documentation therefore served different purposes: intended value,
implementation evidence, executable checks, and the delivered scope.

### Related work

Google Calendar provides the familiar reference for repeated events, multiple
calendars, and a day/week/month workspace. Its
[recurring-event documentation](https://support.google.com/calendar/answer/37115?co=GENIE.Platform%3DDesktop&hl=en)
also illustrates the breadth of mature series editing. Calfinity adopts familiar
calendar navigation while concentrating its implementation on source-date storage
and the selected recurrence rules, rather than attempting feature parity.

Apple Calendar is a complementary client: Apple's
[iPhone account guide](https://support.apple.com/en-ie/guide/iphone/ipha0d932e96/26/ios/26)
documents adding a CalDAV account using server and account information. Calfinity
implements that protocol boundary so users can keep a native calendar interface.
An ICS download offers a simpler alternative for transferring a snapshot, but a
download alone cannot satisfy two-way synchronization. The project therefore
separates export, read-only subscriptions, and editable CalDAV access.

## 2. Software Technologies and Tool Rationale

The system uses a typed browser application and a Java service backed by a
relational database. The rationale below is based on the problems each technology
solves in the delivered code. Where an original selection discussion was not
recorded, it is an architectural assessment rather than a reconstructed quotation.

**Table 1. Technologies, their purpose, and their location in the released system.**

| Tool or technology                          | Purpose and rationale                                                                                        | Where used / evidence                                                     |
| ------------------------------------------- | ------------------------------------------------------------------------------------------------------------ | ------------------------------------------------------------------------- |
| React 19 and TypeScript 6                   | Component state and typed request/response boundaries; catches mismatched fields before runtime              | [Frontend dependencies][f-package], editor and workspace                  |
| Vite 8                                      | Development proxy and repeatable static production build; fits a browser SPA without server rendering        | [Vite configuration][f-vite], `dist/` output                              |
| Fluent UI 9                                 | Shared dialogs, controls, themes, and accessible interaction primitives                                      | [Workspace][f-workspace], UI components                                   |
| React Big Calendar and date-fns             | Existing calendar grid and range/navigation behavior instead of a custom grid                                | [Frontend dependencies][f-package], calendar display                      |
| Java 21 and Spring Boot 4.1.1               | REST controllers, dependency injection, transactions, and security integration                               | [Backend dependencies][b-pom]                                             |
| Spring Data JPA / Hibernate                 | Relational persistence and optimistic locking without handwritten CRUD SQL for every entity                  | [Event repository][b-repository], [event entity][b-entity]                |
| PostgreSQL / Cloud SQL                      | Durable calendars, memberships, events, and protocol metadata; relational constraints suit ACL relationships | [Schema migrations][b-migrations]                                         |
| Flyway                                      | Versioned schema changes and repeatable application startup                                                  | [Migration regression test][b-migration-test]                             |
| Keycloak / Spring Security OAuth2           | Identity-provider login and JWT verification rather than custom password handling                            | [Security configuration][b-security]                                      |
| Java HijrahDate / Time4J 5.9.4              | Established calendar arithmetic; Umm al-Qura Hijri and Malayali/Kollam conversion                            | [Conversion strategies][b-converters], [dependencies][b-pom]              |
| ical4j 4.4.0 / CalDAV                       | Parse iCalendar resources and support a standards-based mobile integration                                   | [CalDAV adapter][b-adapter]                                               |
| Vitest / React Testing Library / jsdom      | Fast component and API-client tests with controlled responses                                                | [Frontend test sources][f-src]                                            |
| JUnit / MockMvc / H2 / JaCoCo               | Pure logic, API/service integration, isolated persistence, and measured coverage                             | [Backend tests][b-tests], [coverage configuration][b-pom]                 |
| Python / Selenium / Chrome                  | Real browser checks against the complete local application stack                                             | [Browser suite][f-selenium]                                               |
| GitHub Actions / GitHub Pages               | Automated verification and a publicly readable report                                                        | [Frontend CI][f-ci], [backend CI][b-ci], this site                        |
| Cloud Run / Cloud Build / Artifact Registry | Source-to-container deployment and managed application hosting                                               | [Deployment guide][b-install]                                             |
| Docker                                      | Reproducible local PostgreSQL and Keycloak services                                                          | [Local runner][f-local-run]                                               |
| OpenAI Codex / ChatGPT                      | Repository inspection, implementation, test drafting, debugging, and explanation under human direction       | Section 6 and the [agentic report](assets/agentic-ai-workflow-report.pdf) |

The browser's TypeScript types describe expected data but do not validate arbitrary
server responses. Server-side validation remains necessary. Similarly, H2 makes
backend tests repeatable but is not evidence that PostgreSQL migrations execute
correctly. These limits motivated checks at more than one layer.

The team mainly used Codex and ChatGPT. Codex was appropriate for tasks needing
repository access, edits, command execution, and test feedback. ChatGPT supported
explanations, scope decisions, and iterative clarification. The planning sheet
also proposed Claude Code as a second reviewer; the supplied execution evidence
does not establish its use, so it is not counted as an executed tool. Lessons
recorded in the planning document emphasized understanding generated code and
reviewing it rather than accepting output because it looked complete.

## 3. Requirements and MMFs

### Functional and non-functional requirements

Functional requirements concern observable behavior: authenticate; manage owned
calendars; invite and manage members; create, read, update, and delete events;
preview and persist recurrence; preserve source-calendar dates; and synchronize
through CalDAV. Personal data requires identity and current calendar access.
Pending membership must not silently become permission to read or modify events.

Non-functional requirements concern integrity, responsiveness, recoverability,
security, and delivery. A stale version must not overwrite a newer event. Invalid
requests must leave storage unchanged. The UI must preserve drafts on recoverable
failures and avoid claiming success after an uncertain response. Source conversion
must preserve meaning across calendar systems. The performance plan requires five
loads of 100 stored events within two seconds per measured browser load. Builds
must be repeatable, deployable on GCP, and traceable to release commits. Secrets
belong in environment configuration or a secret manager, never in browser bundles.

### MMF 1 — Personal calendars

**User story:** As an individual user, I want a private calendar so I can organize
my own schedule without exposing it to other users.

**Acceptance criteria:** An authenticated user can create, view, rename, recolor,
and delete an owned calendar; only one active personal calendar is allowed; another
user cannot obtain its data without an authorized membership; deletion removes it
from normal reads. The UI handles empty lists and duplicate-create conflicts.

**Final status: Complete.** [Calendar services][b-calendar] and the
[workspace][f-workspace] implement the flow. Controller and permission tests verify
ownership and rejected access. A database/API conflict check complements the UI
guard against duplicate personal calendars.

### MMF 2 — Shared calendars with access-control lists

**User story:** As a group organizer, I want to share a calendar with specific roles
so collaborators can contribute while readers remain unable to change events.

**Acceptance criteria:** An owner can create a group calendar, invite a known user
by email, inspect members, change a member's role, and remove membership. A recipient
can list, accept, or decline invitations. Active members can leave; owners cannot
leave their own calendar through the member action. Pending, removed, and unrelated
users cannot read protected events. Owners/editors can change events; viewers can
read them. Current membership is rechecked when a mutation reaches the backend.

**Final status: Complete.** [Sharing service][b-sharing],
[permission service][b-permission], and [invitation controller][b-invitations]
provide the server-side authority. The UI displays member emails and presents
confirmation and recovery states. Tests distinguish pending access, accepted
roles, owner preservation, and denial without storage changes.

### MMF 3 — One-time and all-day events

**User story:** As a calendar member with editing permission, I want to manage timed
appointments and date-only events so the calendar reflects my plans.

**Acceptance criteria:** Create, read, edit, and delete persisted events; require a
valid title and valid dates; use an explicit time zone for timed events; preserve
date-only all-day semantics with an exclusive end; reject an invalid order or a
stale update; confirm deletion; show saved changes after a reload. Failures retain
the draft and do not show a false successful save.

**Final status: Complete.** [Event service][b-event] implements validation,
authorization, persistence, and version checks; [EventEditor][f-editor] collects
source fields. Selenium exercises creation, reload, edit, and deletion, while
MockMvc and component tests cover validation and failures.

### MMF 4 — Recurring events

**User story:** As a user planning repeated activities, I want to preview and save a
series so I do not create each occurrence separately.

**Acceptance criteria:** Support daily, weekly, selected weekdays, and monthly
rules with positive intervals. End after a count or an inclusive end date; include
the first occurrence in the count. Preview and saved reads must agree. Persist the
rule, support whole-series editing/deletion, and reject rules beyond the configured
occurrence cap instead of silently returning an incomplete result.

**Final status: Complete.** [RecurrenceService][b-recurrence] supplies the rule
logic for validation, preview, and persisted expansion. [Saved-series tests][b-series-tests]
compare API preview with storage-backed occurrence reads. A missing day in a saved
monthly series skips that source month without changing the original anchor day.

### MMF 5 — Non-Gregorian events and recurrence

**User story:** As a user tracking cultural dates, I want to enter and edit Hijri or
Malayalam events in their original system while seeing their Gregorian occurrences.

**Acceptance criteria:** Select Gregorian, Umm al-Qura Hijri, or Malayalam/Kollam;
validate source-specific dates; retain source year/month/day and recurrence in
storage; convert occurrences for display; edit using the original source values;
and apply recurrence to the selected source calendar, including its month/year
boundaries. Preview and saved results must preserve the same meaning.

**Final status: Complete.** [Converter strategies][b-converters],
[persisted occurrence projection][b-occurrences], and the
[non-Gregorian integration PR](https://github.com/bp4k/calfinity-backend/pull/29)
provide implementation and acceptance evidence. Tests cover short Hijri months,
supported-year limits, Malayalam day 32, year rollover, and source preservation.
The display grid uses Gregorian positions; the editor and occurrence data preserve
the source system, which is the selected MMF's requirement.

### MMF 6 — Mobile synchronization through CalDAV

**User story:** As a mobile calendar user, I want my individual or group calendar to
synchronize with my phone so I can work from either interface.

**Acceptance criteria:** Generate and revoke an app credential; discover permitted
calendars; read calendar resources; persist authorized device writes and deletions;
reflect web changes on the client; enforce roles and conditional-write checks;
and demonstrate two-way synchronization on a mobile client.

**Final status: Complete.** [CalDAV service][b-caldav], its adapter and credential
store implement the protocol. A teammate verified that changes on an iPhone
synchronize to Calfinity and changes in Calfinity synchronize back to the iPhone.
That real-device observation supplements API tests; it does not turn a browser
test into a device-interoperability test.

### Prioritization and scope evolution

Identity, persistence, and basic CRUD came first because later features depended
on them. Recurrence preview preceded saved recurrence; export/subscription work
preceded two-way CalDAV. Non-Gregorian inputs and stored-series expansion closed a
gap where conversion existed without a complete editor-to-storage workflow. The
sequence favored end-to-end user value over disconnected helper functions.

The testing-plan examples include Hebrew cases, whereas the selected MMF document
names Hijri and Malayalam. The [test-plan mapping][b-plan] explicitly records that
difference instead of relabeling those tests as passing. Early suggestions such as
MongoDB, a provider-specific Google integration, and an optional AI assistant were
also narrowed to the delivered architecture and selected scope. Complete MMF status
is therefore a scoped implementation judgment, not a claim to implement every idea
in the planning materials or every behavior in a mature calendar standard.

## 4. Architecture and Design

### Whole-system architecture

[![Browser, identity, REST and CalDAV boundaries, and shared PostgreSQL persistence](assets/architecture.svg)](assets/architecture.svg)

_Figure 1. System architecture. Web and CalDAV requests share event and permission
services; calendar conversion is a backend responsibility._

The frontend is a single-page application. Its workspace owns selected calendars,
visible ranges, and editor state. Typed API modules handle request paths and payloads.
The shared HTTP client attaches current credentials and distinguishes API errors
from network errors. The browser requests occurrence data for a range rather than
implementing a second recurrence engine.

The backend separates HTTP controllers from application services and persistence.
Controllers obtain authenticated subjects and map status/error responses. Services
enforce role requirements, validate domain values, and run mutations in transactions.
Repositories manage calendars, memberships, users, and event definitions. An event
stores source dates and its recurrence rule; generated occurrences are projections,
not independent rows that must all be updated whenever a series changes.

`CalendarConversionService` selects the implementation for a source calendar.
`StoredEventOccurrenceSource` reads active events, expands saved recurrence, converts
dates, and filters overlaps. The same occurrence interface supports web display and
export. CalDAV adapts protocol resources to the existing event service, retaining
one permission and validation model instead of maintaining a second event database.

### GCP deployment

[![Source build, Cloud Run frontend and backend, database, and configuration dependencies](assets/deployment.svg)](assets/deployment.svg)

_Figure 2. Deployment view. Both application services run on Cloud Run in us-east1;
PostgreSQL persists in Cloud SQL. Runtime secrets and the identity provider are
external configuration dependencies. The diagram does not assume where Keycloak is hosted._

Cloud Build/buildpacks produce application containers from source. Cloud Run serves
the browser bundle and the Java API separately. The static frontend needs the
backend's public API URL at build time, because a development proxy is not part of
the deployed static server. Cloud Run terminates HTTPS and supplies the runtime
port. The backend honors forwarded headers so generated OAuth redirects retain
the public HTTPS scheme.

The configured Cloud SQL socket factory connects the Java application to PostgreSQL.
Runtime identity needs database-connectivity and secret-access permissions. The
database and identity-provider secrets are not browser configuration. GitHub Pages
hosts this report separately from the application. A passing Pages build verifies
publication, while application CI verifies code and tests; neither alone proves a
Cloud Run revision has been deployed.

### Sequence through one MMF

[![UML sequence of saving a recurring event and reading persisted occurrences](assets/event-sequence.svg)](assets/event-sequence.svg)

_Figure 3. MMF 4 save-and-display sequence. The diagram collapses the occurrence
controller/source into the read path; source dates and rules are persisted before
the UI reloads projected occurrences._

On Save, the editor submits the selected calendar, source dates, time zone, and
rule. JWT processing establishes the subject. The event service checks the current
role, validates the source dates and local times, checks recurrence bounds, then
flushes the event. An update additionally compares the supplied version with the
stored version and relies on JPA optimistic locking for concurrent writes. The UI
then reloads the current visible occurrence range without resetting navigation.

Failure paths are part of the design: invalid fields return an error before a
successful persistence response; revoked permission denies the write even if the
form opened earlier; stale versions produce a conflict; failed network calls retain
the editor values. A refresh may reveal a mutation that reached the server before
a connection failed, so the client avoids automatically replaying writes.

### Decisions and alternatives

**Table 2. Key design decisions and their consequences.**

| Decision                           | Alternative considered in planning or available technically   | Impact and tradeoff                                                                                                    |
| ---------------------------------- | ------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------- |
| Store source date and rule         | Store only converted Gregorian timestamps or generated copies | Preserves cultural meaning and editing; requires projection logic and variant-aware validation                         |
| Backend owns conversion/recurrence | Duplicate expansion in the browser                            | One rule implementation serves preview/read/export; preview requires API access                                        |
| PostgreSQL with JPA/Flyway         | Originally proposed MongoDB/Atlas                             | Clear relationships and schema evolution; migration ordering becomes a delivery concern                                |
| OIDC identity provider             | Custom application password store                             | Reuses identity infrastructure; introduces redirect, issuer, and refresh configuration dependencies                    |
| Optimistic event versioning        | Last write wins                                               | Detects lost updates; users must reload a stale editor rather than overwrite silently                                  |
| Bounded whole-series recurrence    | Unlimited generation or per-instance persistence              | Predictable work and simpler updates; richer series operations require a separate extension                            |
| CalDAV boundary adapter            | Provider-specific synchronization as the first integration    | Meets the selected mobile MMF using a common protocol; protocol and conditional-write handling require dedicated tests |
| Separate frontend/backend services | One application serving all assets and APIs                   | Independent builds and ownership; API URL, CORS, and rollout order must be coordinated                                 |

The most consequential tradeoff is preserving a source definition while deriving
Gregorian occurrences. This makes the domain model more faithful, but a simple
timestamp test cannot verify it. Tests must assert both the returned instant and
the retained source fields. Another important boundary is authorization: hiding a
button improves the experience, but service-level checks protect data when a caller
bypasses the UI or a role changes during an open editing session.

## 5. Design Patterns

The following patterns are demonstrated by released participants and dependencies,
rather than inferred from class names alone. Repository is an enterprise application
pattern; Strategy and Adapter describe concrete behavioral/structural relationships.

### Pattern 1 — Strategy: calendar conversion

**Problem and choice.** Gregorian, Hijri, and Malayalam dates need different
validation and conversion rules. A large conditional inside every caller would
duplicate calendar knowledge. `CalendarConverter` defines the common operations;
`GregorianConverter`, `HijriConverter`, and `MalayalamConverter` implement them.
`CalendarConversionService` receives the implementations through dependency injection
and selects exactly one matching strategy.

[![UML class participants for conversion Strategy](assets/strategy.svg)](assets/strategy.svg)

_Figure 4. Strategy participants: the conversion service is the context,
CalendarConverter is the strategy interface, and the three converters are concrete strategies._

**Code evidence:** [strategy interface][b-converter-interface],
[selection context][b-conversion], and [concrete converters][b-converters].
The selection code rejects zero or multiple matches instead of choosing an
arbitrary implementation:

```java
List<CalendarConverter> matches = converters.stream()
        .filter(converter -> converter.supports(system)).toList();
if (matches.size() != 1) {
    throw new IllegalStateException("Expected one converter for " + system + ", found " + matches.size());
}
return matches.getFirst();
```

_Listing 1. Excerpt from CalendarConversionService.getConverter at the backend release commit._

**Impact and drawbacks.** Callers depend on one interface and tests can exercise
each calendar independently. Conversion changes remain localized. Adding a calendar
still requires coordinated enum, UI, persistence, recurrence, and test work; the
pattern does not make those integration requirements disappear. An injected list
also means ambiguous registration is discovered at selection time, which is why
explicit validation is important. The runtime checks and source-calendar tests
make that failure diagnosable rather than silently incorrect.

### Pattern 2 — Repository: event persistence

**Problem and choice.** Event validation and permissions should not depend on
manually constructing SQL for every operation. `EventService` depends on the
`EventRepository` interface, which extends Spring Data's `JpaRepository` for
`EventEntity`. Spring supplies the implementation. Named queries encode active-event
and non-deleted-calendar filtering; the service remains responsible for authorization.

[![UML class participants for the event Repository pattern](assets/repository.svg)](assets/repository.svg)

_Figure 5. Repository participants. The generated JPA implementation maps the
event entity to persistence; EventService owns business rules and transactions._

**Code evidence:** [EventRepository][b-repository], [EventService][b-event], and
[EventEntity][b-entity]. Creation is concise because validation and persistence have
separate responsibilities:

```java
@Transactional
public EventResponse createEvent(String userId, CreateEventRequest request) {
    return toResponse(events.saveAndFlush(validatedEvent(userId, request)));
}
```

_Listing 2. EventService.createEvent at the backend release commit._

**Impact and drawbacks.** Storage-related queries have a defined home, service tests
can focus on behavior, and repository tests exercise persistence. Transactional
flushes surface failures before the API reports success. Long derived-query names
become hard to read, and framework-generated SQL can hide performance costs. The
repository is also not an access-control boundary: direct access must be preceded
by permission checks. H2 tests cannot fully characterize production PostgreSQL,
so migration and real-stack checks remain necessary.

### Pattern 3 — Adapter: iCalendar to application events

**Problem and choice.** CalDAV clients exchange iCalendar text, resource names,
UIDs, ETags, and WebDAV messages. The internal application works with typed event
requests and services. `CalDavCalendar` adapts between these representations,
while `CalDavService` coordinates protocol writes with the existing `EventService`.
This is a static boundary adapter rather than a claim that the class implements
a nonexistent Java target interface.

[![UML class participants for the CalDAV Adapter pattern](assets/adapter.svg)](assets/adapter.svg)

_Figure 6. Adapter participants. Protocol data is translated into the event
service's DTO contract, keeping existing validation and permissions authoritative._

**Code evidence:** [CalDavCalendar][b-adapter], [CalDavService][b-caldav], and
[CreateEventRequest][b-create-dto]. The adapter's `Parsed` record carries the UID,
typed event request, and original calendar data; `parse(calendarId, body)` validates
the resource envelope before constructing that request. `writeProjected` performs
the reverse boundary translation for clients.

**Impact and drawbacks.** Web and phone writes share business rules rather than
forking validation. Protocol metadata can evolve without changing the editor's API.
The cost is a substantial compatibility boundary: unsupported recurrence forms,
resource identity, escaping, and source-calendar projections need explicit handling.
Non-Gregorian series are projected as Gregorian dates, so protocol representation
does not replace the original stored calendar definition. The adapter's dedicated
parser, controller, and conditional-write tests are essential maintenance costs.

## 6. AI-Assisted Implementation and Agentic Workflow

### Concrete implementation examples

Codex was used as a tool-using collaborator: inspect files, propose or edit a small
change, execute checks, inspect failures, and prepare a reviewable branch. The team
specified user-facing behavior and scope. Generated code was evaluated through
diffs, tests, API contracts, and teammate review rather than treated as authoritative.
The following prompt excerpts come from the project conversation; the linked PRs
provide persistent evidence of the resulting artifacts.

**Table 3. Real prompt examples, produced artifacts, and human direction.**

| Prompt excerpt                                                                                                           | AI-assisted output / evidence                                                                                                               | Human decision or correction                                                                      |
| ------------------------------------------------------------------------------------------------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------- |
| “Backend recurrence persistence … Store recurrence rules during event creation/update and expand saved recurring events” | [Backend PR 25](https://github.com/bp4k/calfinity-backend/pull/25): stored rules and occurrence expansion                                   | Chose persistence beyond preview; kept the feature scoped and reviewable                          |
| “Backend invitation acceptance … List a user's pending invitations and accept them”                                      | [Backend PR 26](https://github.com/bp4k/calfinity-backend/pull/26) and [frontend PR 17](https://github.com/bp4k/calfinity-frontend/pull/17) | Defined the recipient workflow and required the UI to use server-side identity                    |
| “Use minimal/simpl[e] code changes” for leaving, declining, emails, view highlight, and session recovery                 | [Backend PR 30](https://github.com/bp4k/calfinity-backend/pull/30), [frontend PR 21](https://github.com/bp4k/calfinity-frontend/pull/21)    | Specified the five observable behaviors and requested small changes compatible with teammate work |
| “Look into this to determine the root [cause] so we can fix it” after cloud startup failure                              | [Backend PR 16](https://github.com/bp4k/calfinity-backend/pull/16): migration collision fix and regression test                             | Required evidence from before/after failure when cloud access was unavailable                     |
| “Wait this should've been made on a new branch off of main”                                                              | Corrected branch/PR delivery process in the development conversation                                                                        | Human review caught an unacceptable integration action and required its correction                |

These examples show human changes to requirements and workflow. They do not prove
that a person hand-edited every resulting line. The available record supports
manual review, acceptance decisions, and a specific hand-checked calendar example;
it does not support inventing a count of manually rewritten lines.

### The bounded agentic task

The separate [Agentic AI Workflow Report](assets/agentic-ai-workflow-report.pdf)
documents the original experiment in detail. Its scope was monthly, all-day,
count-based Hijri recurrence. One Codex agent inspected the starter repository,
implemented the rule using Java's Umm al-Qura `HijrahDate`, checked expected dates
with .NET's `UmAlQuraCalendar`, added six JUnit cases, and ran the suite. Seven tests
passed including the pre-existing application test. The code was recorded in
[commit f5c9fdd](https://github.com/bp4k/calfinity-backend/commit/f5c9fdd25e67c29c8d20ee3c40a24122ac3d62aa)
and merged through [backend PR 1](https://github.com/bp4k/calfinity-backend/pull/1).

**Table 4. Agentic task, tools, outcome, and oversight; detailed evidence is in the linked report.**

| Stage                     | Task and tool                                | Recorded outcome                                                           | Human oversight                             |
| ------------------------- | -------------------------------------------- | -------------------------------------------------------------------------- | ------------------------------------------- |
| Bound the work            | Repository inspection, Codex, Git            | Existing code was a starter rather than a ready recurrence service         | Selected a smaller implementation task      |
| Define the rule           | Human clarification and Codex implementation | A day-30 event clamps to day 29 in a short month and restores day 30 later | Team explicitly chose that rule             |
| Implement and cross-check | Java HijrahDate and .NET UmAlQuraCalendar    | Independent expected dates for the same variant                            | Reviewer checked a short-month example      |
| Verify                    | Maven / JUnit                                | Six added cases; seven total passing on the first recorded run             | Reviewed implementation and automated tests |
| Integrate                 | Feature branch and PR                        | Commit f5c9fdd and approved PR                                             | Teammate approval before integration        |

The planned multi-agent setup was not the executed setup: the supplied report
records one agent. It also records no failing test on that first run. Claiming a
multi-agent debate, a repaired failing test, or a measured speedup would therefore
misrepresent the experiment.

The early helper's clamp rule must also be distinguished from the released saved
series engine. [Backend PR 29](https://github.com/bp4k/calfinity-backend/pull/29)
explicitly documents that saved monthly recurrence follows a missing-day skip
policy, while the historical standalone helper retains its original clamp rule.
This distinction matters: the early experiment demonstrates a bounded calculation,
while the final integrated feature is verified by preview-versus-persistence tests.

### Productivity, quality, and verification

AI reduced the amount of repetitive request, DTO, validation, and test scaffolding
that had to be drafted from scratch. The direct evidence is the completed artifacts
and repeated small PRs, not a measured percentage reduction in development time.
No paired human-only timing study was recorded. The strongest supported quality
examples are explicit boundary checks, draft preservation, optimistic conflicts,
and the migration-discovery regression added after a deployment failure.

The failures were instructive. A green H2-based backend suite initially missed a
duplicate Flyway version that prevented production startup. A branch-selection
mistake required human correction. Documentation initially included device checks
beyond the verified iPhone result and needed narrowing. These cases show that
plausible generated output can be technically or procedurally wrong even when the
requested feature appears present.

The acceptance process was to review the diff, run relevant tests, examine CI on
the actual head commit, resolve integration conflicts, and obtain teammate approval.
For time-sensitive or calendar-specific behavior, the team used deterministic
reference values and independent checks. AI helped generate hypotheses and execute
the verification process; acceptance remained a human decision supported by tools.

## 7. Testing Strategy, Execution and AI Tool Analysis

### 7.1 Strategy and test layers

The testing strategy combines behavior-first cases with implementation-aware cases.
Black-box checks ask what an authenticated user or API caller can observe.
White-box checks target decisions, permission branches, validation combinations,
and storage effects. Neither alone establishes the whole system: a rendered
component with mocked responses does not prove database persistence, and a service
unit test does not prove the login callback works in a browser.

**Table 5. Test layers, tools, purposes, and boundaries.**

| Layer                           | Tools and examples                                     | What the check establishes                                                  | Boundary                                              |
| ------------------------------- | ------------------------------------------------------ | --------------------------------------------------------------------------- | ----------------------------------------------------- |
| Pure logic                      | JUnit: recurrence and conversion                       | Date arithmetic, invalid inputs, counts, inclusive limits                   | No real HTTP, database, or device                     |
| Service/persistence integration | Spring Boot tests, JPA, H2                             | Membership decisions, transactional storage, unchanged data after rejection | H2 is not PostgreSQL                                  |
| HTTP/API                        | MockMvc, test JWT principals                           | Routes, request validation, status codes, role enforcement                  | Does not execute real OIDC login                      |
| Frontend component/client       | Vitest, Testing Library, jsdom                         | User interactions, typed payloads, drafts, cancellation, error recovery     | HTTP often mocked; no real device                     |
| System/browser                  | Selenium, Chrome, PostgreSQL, Keycloak, built frontend | Login and persisted CRUD through the complete local stack                   | Seven selected cases; pinned backend revision         |
| Real device                     | Teammate iPhone CalDAV test                            | Phone-to-web and web-to-phone interoperability                              | Reported device observation, not instrumented latency |
| Delivery regression             | Flyway discovery test and CI build                     | Duplicate migration detection and repeatable build checks                   | Not a complete production rollout acceptance test     |

Tests use isolated data and test principals. The Selenium suite creates and cleans
up its calendars, uses a dedicated local identity realm, fixes browser time zone to
UTC, and observes calendar readiness rather than assuming a fixed sleep is enough.
The production-build preview and real PostgreSQL/Keycloak services make that layer
more realistic than a browser driving a mocked UI. Component tests stay valuable
because they can cheaply force errors and race conditions that are difficult to
reproduce reliably in a full browser run.

White-box supplements include masking MC/DC decision pairs. For example,
[CalendarPermissionMcdcTest][b-permission-mcdc] changes conditions such as missing
identity, owner status, active membership, and insufficient role to demonstrate
their independent effect on decisions. Such decision-pair evidence is stronger
than asserting only that each line executed. JaCoCo measures line and branch
coverage, however; its percentage is not itself an MC/DC measurement.

### 7.2 Executed results and coverage

Release CI provides immutable associations between source and results.
[Backend run 47027928963](https://github.com/bp4k/calfinity-backend/actions/runs/47027928963)
verified `a8e2427` with 536 tests, zero failures/errors/skips, and passing coverage
checks. [Frontend run 47027978978](https://github.com/bp4k/calfinity-frontend/actions/runs/47027978978)
verified `7073950` with 289 tests in 24 files plus lint, formatting, type checking,
and a production build. These are test-case totals, not a count of distinct user requirements.

[Selenium run 47027978875, attempt 2](https://github.com/bp4k/calfinity-frontend/actions/runs/47027978875/attempts/2)
passed all seven cases in 22.829 seconds of unittest execution. The earlier attempt
timed out on BB-05 event editing. A rerun on the same frontend commit passed, so the
report retains that history instead of presenting the rerun as a code fix. A single
successful rerun establishes the recorded passing result, not the absence of flaky behavior.

**Table 6. Representative test cases, expected outcomes, and recorded results.**

| Case / source                     | Input or action                                                | Expected outcome                                       | Actual evidence and result                                          |
| --------------------------------- | -------------------------------------------------------------- | ------------------------------------------------------ | ------------------------------------------------------------------- |
| BB-01 / BB-02, Selenium           | Valid / invalid local credentials                              | Calendar workspace / provider sign-in error            | Both passed in attempt 2                                            |
| BB-03 / BB-04, Selenium           | Create April 5 timed event; reload                             | Event remains with saved title and time                | Both passed in attempt 2                                            |
| BB-05, Selenium                   | Change title and time                                          | Edited event shown                                     | Attempt 1 timeout; attempt 2 passed on unchanged frontend SHA       |
| BB-06, Selenium                   | Delete event; reload                                           | Event remains absent                                   | Passed in attempt 2                                                 |
| BB-07–BB-09, editor and API       | Blank title, reversed/equal explicit times                     | Validation errors and no invalid persistence           | Release component/API suites passed                                 |
| BB-10 / BB-11 / BB-19, recurrence | Daily/weekly recurrence and inclusive end                      | Correct starts, count, and inclusive bound             | Release recurrence/API suites passed                                |
| BB-12–BB-14, access               | Accept invitation; viewer attempts write; unrelated user reads | Activated allowed role; denied unauthorized operations | Release invitation/event/permission suites passed                   |
| Source-calendar series            | Hijri short month; Malayalam day 32; update and read           | Correct projection with original source retained       | Release source-series/conversion suites passed                      |
| Stale update                      | Submit prior event version                                     | Conflict; newer data unchanged                         | EventControllerTest suite passed                                    |
| CalDAV conditional write          | Missing/stale If-Match, unauthorized role, valid resource      | Precondition/access rejection or authorized save       | CalDAV suites passed: 31 cases across three classes                 |
| Migration discovery               | Duplicate production migration version                         | Test fails before fix, passes after correction         | Reproduction documented in backend PR 16; release regression passed |
| iPhone two-way sync               | Change phone event; change web event                           | Each change reaches the other interface                | Passed, reported by teammate and recorded in release notes          |

**Table 7. Backend coverage reproduced from the exact v2.0 source using JaCoCo 0.8.13.**

| Measure      | Covered | Missed | Coverage |
| ------------ | ------: | -----: | -------: |
| Lines        |   1,707 |     39 |   97.77% |
| Branches     |     859 |    156 |   84.63% |
| Instructions |   9,766 |    415 |   95.92% |
| Methods      |     439 |     13 |   97.12% |

The application-wide line and branch values above include the instrumented classes
reported by JaCoCo; they are not rounded claims of complete coverage. The Maven
configuration separately enforces **100% line and branch coverage on nine named
classes**, including sharing, permission, provisioning, and selected recurrence
classes. Passing those gates does not imply 100% coverage of the entire backend.
The frontend release workflow does not produce a coverage percentage, so no
frontend percentage is inferred from its 289 passing tests.

### 7.3 Performance and plan traceability

BB-18 seeds 100 real stored events and measures each browser reload until all
matching event elements are present. Its release run recorded the following
values in seconds:

**Table 8. Five measured local-stack browser loads from the passing release system-test run.**

| Load | Measured seconds | Two-second criterion       |
| ---- | ---------------: | -------------------------- |
| 1    |            0.233 | Pass                       |
| 2    |            0.221 | Pass                       |
| 3    |            0.209 | Pass                       |
| 4    |            0.186 | Pass                       |
| 5    |            0.206 | Pass                       |
| Mean |            0.211 | All five individually pass |

The maximum was 0.233 seconds, 1.767 seconds below the threshold. The sample is
five warm/local-stack browser reloads, not a production load test, a concurrency
benchmark, or an estimate of iPhone synchronization time. Environment, dataset,
and readiness condition matter when interpreting this result.

The [test-plan mapping][b-plan] covers BB-01–BB-20 and WB-01–WB-14. Thirty of those
34 identifiers map to supported behavior at one or more layers; four describe
unimplemented Hebrew display/conversion cases. Thus supported-behavior traceability
is **30/34 (88.2%)**, while Selenium implements **7/20 (35%)** of the numbered
black-box plan cases. Neither fraction is code coverage. A mapped case may be
supported by component/API tests rather than a literal end-to-end execution of the
original procedure. This distinction prevents a 536-test total from being mistaken
for completion of every planned acceptance procedure.

### 7.4 AI in black-box and white-box testing

For black-box testing, AI helped turn requirements into observable cases and
implement request/interaction scaffolding. Prompts emphasized validation, failed
saves, permissions, persistence, and the supplied testing document. The resulting
tests ask whether a user sees a persisted edit, whether an invitation activates the
offered role, and whether invalid input produces an error without success feedback.
The black-box oracle must still come from the requirement, not from copying the
implementation's current answer.

For white-box testing, AI-assisted inspection identified decision conditions and
proposed edge cases. Named MC/DC test classes show the independent-condition
approach. Permission tests distinguish an absent membership, a pending membership,
and an active role; recurrence tests distinguish absent and invalid bounds, selected
weekdays, and inclusive termination. Human review is needed to verify each proposed
pair really changes one effective condition under short-circuit evaluation.

The clearest independent-oracle example is the original agentic task: Codex checked
Java Hijri results with .NET's implementation of the same Umm al-Qura variant.
Different variants would not provide a valid cross-check. The team manually checked
the short-month behavior and reviewed the code. This addresses a central AI testing
risk: generated implementation and generated expected values can agree because
they share the same mistaken assumption.

### 7.5 Comparative analysis with measurements

The evidence supports a comparison of conventional behavior checks and additional
decision-focused checks, along with a bounded AI implementation case. It does not
include a controlled human-only versus AI authoring-time experiment. To add a
reproducible quantitative comparison, we ran two configurations on **identical
backend v2.0 production source** in an isolated temporary checkout, using Java 21,
Maven 3.9.16, JUnit, H2, and JaCoCo. Configuration A excludes `*McdcTest`; configuration
B runs the complete release suite. Clean output prevents coverage from carrying
between configurations.

**Table 9. Same-source testing comparison: behavior-suite baseline versus full suite with MC/DC supplements.**

| Measurement                  | A: without MC/DC supplements | B: complete release suite |              Difference |
| ---------------------------- | ---------------------------: | ------------------------: | ----------------------: |
| Executed test cases          |                          450 |                       536 |                     +86 |
| Failures / errors / skipped  |                    0 / 0 / 0 |                 0 / 0 / 0 |               Both pass |
| Line coverage                |                       97.42% |                    97.77% | +0.34 percentage points |
| Branch coverage              |                       83.74% |                    84.63% | +0.89 percentage points |
| Sum of JUnit suite durations |                      29.215s |                   32.748s |                 +3.533s |

This is a **test-selection ablation**, not an AI-versus-human authorship experiment.
Both groups may contain AI-assisted work. Its valid use is to measure what the
decision-focused supplements contribute beyond the behavior-oriented baseline;
it cannot establish that AI caused that difference or is faster than a person.
Execution times come from one run per configuration on one workstation and are
sensitive to JVM startup, filesystem behavior, and test ordering. They are not
development-time measurements.

**Table 10. AI-assisted versus traditional testing across the required evaluation dimensions.**

| Dimension        | Traditional approach / baseline                                                                     | AI-assisted approach / observed evidence                                                                     | Supported conclusion and limitation                                                                                          |
| ---------------- | --------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------ | ---------------------------------------------------------------------------------------------------------------------------- |
| Development time | A person derives cases, writes setup/assertions, and reviews outputs; no timed control was recorded | Codex implemented the bounded helper, six cases, and an independent cross-check; first recorded suite passed | Connected steps were completed, but hours saved and a speedup percentage are not measurable from this record                 |
| Defects found    | Human review sets rules and checks behavior; the early helper's manual short-month check passed     | Tool-assisted diagnosis identified the duplicate Flyway version; regression reproduced it before the fix     | At least one documented production-startup defect has reproduction evidence; no comparative defect-discovery rate is claimed |
| Coverage         | Requirements-based cases validate useful behavior; Table 9 provides the non-MC/DC baseline          | Decision supplements exercise additional conditions; Table 9 reports their measured effect                   | Structural depth can be measured; test authorship alone does not prove causation                                             |
| Edge cases       | Domain knowledge identifies what an outcome should mean                                             | AI helps enumerate source-year bounds, missing days, stale versions, revoked roles, and network errors       | Edge-case breadth improves when the requirement and oracle are independently checked                                         |
| Ease of writing  | Manual setup is repetitive but makes assumptions visible                                            | Reusable fixtures and generated scaffolding reduce drafting effort                                           | Qualitative benefit supported by repeated fixtures/PRs; no measured typing-time reduction                                    |
| Maintenance      | Explicit cases remain reviewable but require updates when behavior changes                          | Drafted tests also need updates; stale non-Gregorian rejection expectations were replaced in PR 29           | Human review must distinguish obsolete expectations from genuine regressions                                                 |
| Reliability      | A person can interpret unusual failures but repeated manual checks vary                             | Automated cases repeat consistently, yet BB-05 had a timeout before an unchanged rerun passed                | Automation adds repeatability, not an automatic guarantee of a stable oracle or browser synchronization                      |

The migration incident is especially useful evidence. [PR 16](https://github.com/bp4k/calfinity-backend/pull/16)
records that a sharing migration and event migration both used version 2. Application
tests had Flyway disabled, so they passed while startup failed. The fix renamed the
event migration to version 4, reproduced startup against PostgreSQL, and added a
discovery regression that fails with the duplicate. The verified suite at that
milestone had 290 passing tests; the release has 536. That increase is **246 cases
(84.8%)**, but it also reflects added functionality and cannot be attributed solely
to AI or treated as a measure of defects prevented.

The comparison therefore favors a combined method. Human/domain reasoning supplies
the rule, AI helps explore and draft checks, deterministic tools execute them, and
reviewers assess whether the result is meaningful. Stronger future evaluation would
randomize matched tasks between human-only and assisted authors, record drafting
and correction time, seed identical faults, and compare detected faults and coverage.
That experiment was not performed for this release, so its results are not invented here.

## 8. Deployment and Delivery

### Build and run

The [frontend Install Guide][f-install] and [backend Install Guide][b-install]
contain complete setup and troubleshooting instructions. The short build sequence is:

```bash
# Frontend, Node.js 22
npm ci
npm run lint
npm run typecheck
npm run format:check
npm test
npm run build

# Backend, Java 21, from its own repository
./mvnw --batch-mode clean verify
```

_Listing 3. Verification and build commands, run in the respective repository directories._

Vite produces `dist/`; the frontend production start command serves that directory
with SPA fallback. Maven creates the executable backend JAR. For full local testing,
`./LOCAL_RUN.sh run` in the frontend repository starts PostgreSQL and Keycloak through
Docker and starts both applications. Generated environment files, logs, and process
IDs remain in ignored `.local-run/`. `stop` retains data. No report verification
command should run destructive cleanup against a teammate's working database.

### Configuration, secrets, and GCP

The browser needs public `VITE_API_BASE_URL` at build time. Local `/api/v1` requests
use the Vite proxy; production points to the backend HTTPS URL. Backend runtime
configuration supplies `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD`,
`IDP_URI`, `IDP_CLIENT_ID`, `IDP_CLIENT_SECRET`, and `VALID_REDIRECTS`. Optional
`RECURRENCE_MAX_OCCURRENCES` controls the default cap of 500. Redirect allow-lists
must exactly match the frontend callback, and the provider must permit the backend
OAuth callback.

The documented Cloud Run process uses `gcloud run deploy --source .` with the
appropriate project, region, runtime identity, Cloud SQL connection, and secret
bindings. Source builds use Cloud Build/buildpacks and Artifact Registry; a checked-in
application Dockerfile is not required by that deployment path. The frontend runs
`gcp-build`, then serves static assets using Cloud Run's `PORT`. The backend uses its
Java build and runtime configuration. Source deployment and the actual project's
IAM/database/issuer setup are separate steps.

No password or service-account file is needed in the repository. Local secrets
remain in ignored files; production secrets should be injected through environment
configuration or Secret Manager. Every `VITE_` value is public. The CalDAV credential
store generates random 32-byte app passwords and stores their SHA-256 hashes;
the plaintext is returned at creation for client setup. Screenshots and reports
must not expose credentials, tokens, secret-bearing links, or local environment files.

### CI, delivery, and release traceability

Frontend Actions installs locked dependencies, lints, type-checks, checks formatting,
runs tests, builds, and uploads a seven-day build artifact. A separate workflow runs
the seven Selenium cases. Backend Actions runs clean Maven verification and its
coverage gates. These repository workflows are CI; they do not themselves perform
Cloud Run deployment. An external cloud build/deploy process or authorized maintainer
handles delivery, followed by application checks.

The Selenium workflow deliberately checks out backend commit `e36d825`, not the
backend `v2.0` tag. This makes that browser run reproducible but means its result is
evidence for the pinned cross-repository pair. The full backend release is separately
verified by its Maven suite. Tests on one repository's head should not be presented
as proof of a different deployed combination.

**Table 11. Deployed services, source repositories, and frozen release links.**

| Artifact                        | URL                                                                                                                             |
| ------------------------------- | ------------------------------------------------------------------------------------------------------------------------------- |
| Live web application            | [Calfinity on Cloud Run](https://calfinity-frontend-760370691478.us-east1.run.app)                                              |
| Live backend                    | [Backend on Cloud Run](https://calfinity-backend-760370691478.us-east1.run.app)                                                 |
| Frontend repository and release | [Source](https://github.com/bp4k/calfinity-frontend) · [v2.0](https://github.com/bp4k/calfinity-frontend/releases/tag/v2.0)     |
| Backend repository and release  | [Source](https://github.com/bp4k/calfinity-backend) · [v2.0](https://github.com/bp4k/calfinity-backend/releases/tag/v2.0)       |
| Report and agentic evidence     | [GitHub Pages](https://bp4k.github.io/calfinity-backend/) · [Agentic AI Workflow Report](assets/agentic-ai-workflow-report.pdf) |
| Release notes                   | [Frontend][f-notes] · [Backend][b-notes]                                                                                        |

Publishing this report updates documentation after the source tags. It does not
retag the code used for the implementation interview. Rerunning a workflow on the
same commit also leaves the release unchanged.

## 9. Challenges and Innovations

### Source-calendar meaning across layers

The hardest domain issue was keeping original dates useful after conversion.
Converting a Hijri date once and then applying Gregorian monthly recurrence would
lose the original rule. The solution stores source fields and expands each series
in its source system before producing display instants. Tests compare preview,
saved reads, updates, and export, so a correct helper is not mistaken for a correct
feature. Short months and Malayalam day 32 make this boundary visible in tests.

The early agentic clamp experiment and final saved-series skip policy also show
why naming and traceability matter. Both algorithms can be internally consistent,
yet only one is the actual saved-series behavior. The report links the relevant
artifacts rather than presenting an old demonstration as final application evidence.

### Integration failures hidden by passing tests

Duplicate Flyway versions exposed a gap between isolated test configuration and
production startup. The team solved the collision with a minimal migration rename
and added a regression at the missing boundary. This is a stronger response than
only rerunning existing tests: it changes what future green builds establish.
Forwarded HTTPS handling and the production API URL similarly required deployment
reasoning beyond unit-test correctness.

### Concurrent teamwork and UI state

Features were implemented across two repositories while teammates changed the
editor and workspace. Small branches, API contracts, merging current main, and
targeted conflict resolution helped integration. Runtime roles and optimistic
versions address a different concurrency problem: even a reviewed UI can hold stale
state when another user edits an event or revokes membership. Server checks protect
those cases; frontend recovery preserves work without silently overwriting data.

### Distinctive approaches

The strongest technical combination is source-preserving cultural recurrence with
standard mobile interoperability. CalDAV exposes Gregorian-compatible resources
while the application retains its richer source definition. A common service layer
keeps web and device writes subject to the same validation and roles. The testing
approach combines reference-date cross-checks, decision-pair tests, storage-backed
API checks, and a real browser stack. AI contributed useful breadth, but independent
oracles and human review made that breadth credible.

## 10. Project Outcomes and Evaluation

**Table 12. Final outcomes against the selected MMFs and engineering objectives.**

| MMF / objective                          | Final status                           | Evaluation evidence                                                                      |
| ---------------------------------------- | -------------------------------------- | ---------------------------------------------------------------------------------------- |
| Personal calendars                       | Complete                               | Calendar CRUD and ownership/duplicate rules                                              |
| Shared calendars and ACLs                | Complete                               | Invitations, active roles, leaving/declining, membership and permission tests            |
| One-time and all-day events              | Complete                               | Persisted CRUD, validation, versioning, Selenium lifecycle                               |
| Recurring events                         | Complete                               | Four frequency types, bounded count/until, preview and saved-series tests                |
| Non-Gregorian events and recurrence      | Complete                               | Hijri/Malayalam source preservation, conversions, integrated series tests                |
| Mobile CalDAV synchronization            | Complete                               | Protocol tests and passed two-way iPhone verification                                    |
| Repeatable release verification          | Achieved                               | 536 backend and 289 frontend cases passing; seven browser cases passing on rerun         |
| Planned browser responsiveness check     | Achieved in measured environment       | Five 100-event loads: 0.186–0.233 seconds, each below two seconds                        |
| Public report and source traceability    | Delivered by this documentation change | GitHub Pages, pinned code links, two v2.0 releases                                       |
| Full original testing-plan execution     | Partial relative to the plan           | Four Hebrew case IDs outside implemented systems; browser suite covers seven named cases |
| Quantified AI development-time advantage | Not established                        | No matched human-only timing control; no fabricated speedup                              |

The release meets the six selected MMFs with implementation and test evidence.
Its strongest outcome is completing the whole source-date workflow: input, save,
edit, recurrence, projection, and synchronization. The performance sample meets
the specified browser threshold in its local-stack environment. The coverage data
shows substantial exercised code and stricter gates on selected classes, while
remaining distinct from acceptance coverage and device validation.

The project's evaluation is strongest when claims stay attached to their evidence.
The iPhone observation supports two-way mobile use. Selenium supports selected
browser flows against a pinned stack. H2/API tests support permission and validation
branches. None replaces the others. The timeout on the first browser attempt and
the migration incident demonstrate why a release should be judged by traceable
checks and corrective action, not only by a final green badge.

AI-assisted and agentic work was effective for bounded, testable changes and
repository-level coordination. The original experiment produced a small reviewed
calculation with independent reference dates; later work integrated broader behavior
through incremental PRs. The evidence does not support a numerical productivity
multiplier, autonomous multi-agent review, or an exhaustive defect-free claim.
The useful result is an auditable engineering process with explicit human decisions.

## 11. Future Directions

Future product work should build on the selected release rather than retroactively
change its scope. Useful extensions include richer series editing and exceptions,
additional calendar variants with documented reference data, and broader mobile
interoperability checks. Any new calendar should preserve source meaning and add
known-date, boundary, and preview-versus-storage tests before entering the editor.
Future synchronization work should retain conditional writes and explicit conflict
behavior rather than introduce a second uncoordinated event store.

Testing improvements should align the browser stack with a versioned pair of both
release repositories, retain durable coverage artifacts, and investigate browser
readiness conditions behind intermittent edit timeouts. Production responsiveness
should be measured separately under realistic network and concurrency conditions.
The original testing-plan calendar mismatch should be resolved explicitly when a
new plan is approved.

For AI use, the next improvement is measurement rather than a larger autonomy claim.
Record task start/stop times, prompt iterations, manual corrections, and fault
outcomes prospectively. Compare matched human-only and assisted tasks with the same
oracle and review criteria. A second model or agent can provide useful independent
review only if its actual work and disagreements are recorded; it should not be
claimed from a planning diagram alone.

### Extra Credit — evidence boundaries

The project implements six selected MMFs rather than the minimum four. Their user
stories, acceptance criteria, and statuses appear in Section 3. No extra-credit
submission claim is made here without the required deployed-app screenshots and
team confirmation. The report also does not claim survey completion or a custom
application Dockerfile. The local Docker-based database/provider setup and seven
automated browser cases are documented engineering work; eligibility for a specific
extra-credit category depends on the assignment's separate claim and evidence rules.

## 12. Team Contributions and Professional Presentation

Contribution attribution below uses merged PRs as evidence of submitted work and
the names confirmed by the team. PR authorship identifies accountable integration
work; it does not imply that other teammates gave no review, testing, or design help.

**Table 13. Team contributions with representative merged-PR evidence.**

| Team member                             | Main contributions                                                                                                                                                                       | Representative evidence                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |
| --------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| James Gao (`jambaozi`)                  | Frontend CI; event persistence and CRUD across both repositories; editor and conflict recovery; saved recurrence/invitations; CalDAV; sharing/session integration; release documentation | [Frontend 2](https://github.com/bp4k/calfinity-frontend/pull/2), [9](https://github.com/bp4k/calfinity-frontend/pull/9), [12](https://github.com/bp4k/calfinity-frontend/pull/12), [19](https://github.com/bp4k/calfinity-frontend/pull/19), [21](https://github.com/bp4k/calfinity-frontend/pull/21); [Backend 14](https://github.com/bp4k/calfinity-backend/pull/14), [16](https://github.com/bp4k/calfinity-backend/pull/16), [25](https://github.com/bp4k/calfinity-backend/pull/25), [28](https://github.com/bp4k/calfinity-backend/pull/28), [30](https://github.com/bp4k/calfinity-backend/pull/30) |
| Aaron Channer (`ChefBoyAC`)             | Backend CI and Cloud Run/Cloud SQL configuration; calendar models and CRUD; forwarded HTTPS fix; Hijri/Malayalam conversion                                                              | [Backend 3](https://github.com/bp4k/calfinity-backend/pull/3), [4](https://github.com/bp4k/calfinity-backend/pull/4), [6–8](https://github.com/bp4k/calfinity-backend/pull/6), [10](https://github.com/bp4k/calfinity-backend/pull/10), [23](https://github.com/bp4k/calfinity-backend/pull/23), [27](https://github.com/bp4k/calfinity-backend/pull/27)                                                                                                                                                                                                                                                   |
| Advaith Menon (`advaithm582`)           | OAuth authentication; sharing APIs and permission work; recurrence preview; local runner and UI redesign/profile/multi-calendar workspace                                                | [Backend 2](https://github.com/bp4k/calfinity-backend/pull/2), [9](https://github.com/bp4k/calfinity-backend/pull/9), [11–15](https://github.com/bp4k/calfinity-backend/pull/11), [20](https://github.com/bp4k/calfinity-backend/pull/20); [Frontend 18](https://github.com/bp4k/calfinity-frontend/pull/18), [22](https://github.com/bp4k/calfinity-frontend/pull/22)                                                                                                                                                                                                                                     |
| Shuo Zhang (Jake Zhang, `JakeZhang216`) | Original monthly Hijri agentic experiment; occurrence display and recovery; calendar publishing/subscriptions; production API routing; Selenium system suite                             | [Backend 1](https://github.com/bp4k/calfinity-backend/pull/1), [18](https://github.com/bp4k/calfinity-backend/pull/18), [19](https://github.com/bp4k/calfinity-backend/pull/19), [24](https://github.com/bp4k/calfinity-backend/pull/24); [Frontend 10](https://github.com/bp4k/calfinity-frontend/pull/10), [14](https://github.com/bp4k/calfinity-frontend/pull/14), [15](https://github.com/bp4k/calfinity-frontend/pull/15), [23](https://github.com/bp4k/calfinity-frontend/pull/23)                                                                                                                  |
| Albert Zheng (`AlbertZheng123`)         | Frontend foundation, API integration/login, calendar CRUD, sharing, ICS export; non-Gregorian editor and integrated recurrence support                                                   | [Frontend 1](https://github.com/bp4k/calfinity-frontend/pull/1), [4](https://github.com/bp4k/calfinity-frontend/pull/4), [5](https://github.com/bp4k/calfinity-frontend/pull/5), [7](https://github.com/bp4k/calfinity-frontend/pull/7), [8](https://github.com/bp4k/calfinity-frontend/pull/8), [11](https://github.com/bp4k/calfinity-frontend/pull/11), [20](https://github.com/bp4k/calfinity-frontend/pull/20); [Backend 29](https://github.com/bp4k/calfinity-backend/pull/29)                                                                                                                       |

The site keeps the rubric's numbered sections in order, provides a linked contents
list, captions every figure/table/listing, and uses static SVG diagrams that remain
readable without JavaScript. Code evidence is pinned to release commits; workflow
evidence identifies runs and attempts. The main report is HTML on GitHub Pages;
the linked PDF is the separately supplied Agentic AI Workflow Report.

### Evidence and reproducibility notes

The reference materials were the team's Topic/MMF sheet, Task Assignments sheet,
Testing Plan, and supplied Agentic AI Workflow Report. The release source and CI
results are the implementation evidence. [Machine-readable measurements](assets/test-evidence.json)
record the release hashes, commands, counters, run links, and experimental limits.
The report uses AI assistance in drafting and repository analysis. Product decisions,
teammate-reported observations, measured results, and inferred design rationale are
identified so readers can assess their strength separately.

The frontend repository is private; graders need repository access for its source
and CI links. The report, SVG figures, measurement summary, and agentic attachment
are served from the public backend Pages site. No credentials or personal calendar
data are required to read this report.

[f-package]: https://github.com/bp4k/calfinity-frontend/blob/7073950e0b783c0a5f34e46d51298b3846c7ab5b/package.json
[f-vite]: https://github.com/bp4k/calfinity-frontend/blob/7073950e0b783c0a5f34e46d51298b3846c7ab5b/vite.config.ts
[f-workspace]: https://github.com/bp4k/calfinity-frontend/blob/7073950e0b783c0a5f34e46d51298b3846c7ab5b/src/pages/CalendarWorkspace.tsx
[f-editor]: https://github.com/bp4k/calfinity-frontend/blob/7073950e0b783c0a5f34e46d51298b3846c7ab5b/src/components/EventEditor.tsx
[f-src]: https://github.com/bp4k/calfinity-frontend/blob/7073950e0b783c0a5f34e46d51298b3846c7ab5b/src
[f-selenium]: https://github.com/bp4k/calfinity-frontend/blob/7073950e0b783c0a5f34e46d51298b3846c7ab5b/tests/system/test_calfinity.py
[f-ci]: https://github.com/bp4k/calfinity-frontend/blob/7073950e0b783c0a5f34e46d51298b3846c7ab5b/.github/workflows/frontend-ci.yml
[f-system-ci]: https://github.com/bp4k/calfinity-frontend/blob/7073950e0b783c0a5f34e46d51298b3846c7ab5b/.github/workflows/system-tests.yml
[f-local-run]: https://github.com/bp4k/calfinity-frontend/blob/7073950e0b783c0a5f34e46d51298b3846c7ab5b/LOCAL_RUN.sh
[f-install]: https://github.com/bp4k/calfinity-frontend/blob/7073950e0b783c0a5f34e46d51298b3846c7ab5b/INSTALL_GUIDE.md
[f-notes]: https://github.com/bp4k/calfinity-frontend/blob/7073950e0b783c0a5f34e46d51298b3846c7ab5b/RELEASE_NOTES.md
[b-pom]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/pom.xml
[b-migrations]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/src/main/resources/db/migration
[b-migration-test]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/src/test/java/net/bp4k/locationlens/MigrationDiscoveryTest.java
[b-security]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/src/main/java/net/bp4k/locationlens/config/SecurityConfig.java
[b-repository]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/src/main/java/net/bp4k/locationlens/repository/EventRepository.java
[b-entity]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/src/main/java/net/bp4k/locationlens/entity/EventEntity.java
[b-converters]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/src/main/java/net/bp4k/locationlens/calendar
[b-converter-interface]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/src/main/java/net/bp4k/locationlens/calendar/CalendarConverter.java
[b-conversion]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/src/main/java/net/bp4k/locationlens/service/CalendarConversionService.java
[b-tests]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/src/test/java
[b-ci]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/.github/workflows/backend-ci.yml
[b-install]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/INSTALL_GUIDE.md
[b-notes]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/RELEASE_NOTES.md
[b-plan]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/TEST-PLAN.md
[b-event]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/src/main/java/net/bp4k/locationlens/service/EventService.java
[b-calendar]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/src/main/java/net/bp4k/locationlens/service/CalendarService.java
[b-sharing]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/src/main/java/net/bp4k/locationlens/service/SharingService.java
[b-permission]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/src/main/java/net/bp4k/locationlens/service/CalendarPermissionService.java
[b-invitations]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/src/main/java/net/bp4k/locationlens/controller/InvitationController.java
[b-recurrence]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/src/main/java/net/bp4k/locationlens/service/RecurrenceService.java
[b-series-tests]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/src/test/java/net/bp4k/locationlens/controller/SourceCalendarSeriesControllerTest.java
[b-occurrences]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/src/main/java/net/bp4k/locationlens/service/StoredEventOccurrenceSource.java
[b-adapter]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/src/main/java/net/bp4k/locationlens/caldav/CalDavCalendar.java
[b-caldav]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/src/main/java/net/bp4k/locationlens/caldav/CalDavService.java
[b-create-dto]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/src/main/java/net/bp4k/locationlens/dto/CreateEventRequest.java
[b-permission-mcdc]: https://github.com/bp4k/calfinity-backend/blob/a8e24274fdeba6437985977b3fdde201c21d1678/src/test/java/net/bp4k/locationlens/service/CalendarPermissionMcdcTest.java

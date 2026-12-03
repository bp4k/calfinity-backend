# Project 2 Release Notes

Prepared December 2, 2026. This describes the Project 2 release candidate, including
the sharing/session APIs, non-Gregorian recurrence, and test-plan mapping. It is not a claim that every feature has
been accepted on the deployed service. No release tag is assigned by this PR.

## New features and MMF status

The six entries below follow the team's Topic/MMF document. **Complete** means the
feature is implemented with automated coverage; production acceptance is separate.
**Partial** means a required capability or verification step remains outstanding.

| MMF                                      | Status   | Current behavior                                                                                                                                                     |
| ---------------------------------------- | -------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 1. Personal calendars                    | Complete | Create, view, rename, recolor, and delete an owned calendar; enforce one active personal calendar per user.                                                          |
| 2. Shared calendars and ACLs             | Complete | Group calendars, owner/editor/viewer roles, email-based invitations, acceptance/declining, membership management, and leaving. API permission checks enforce access. |
| 3. One-time and all-day events           | Complete | Create, read, edit, and delete timed/all-day events with field validation, time zones, and conflict handling.                                                        |
| 4. Recurring events                      | Complete | Preview and save daily, weekly, selected-weekday, and monthly series; stop by count or inclusive end date; edit/delete the whole series.                             |
| 5. Non-Gregorian events and recurrence   | Complete | Gregorian, Umm al-Qura Hijri, and Malayalam source-date inputs; preserve source dates and expand occurrences into Gregorian time for display.                        |
| 6. Mobile synchronization through CalDAV | Complete | Two-way CalDAV synchronization is implemented and verified on iPhone: phone changes sync to Calfinity and Calfinity changes sync back to the phone.                  |

Additional features include a Fluent UI calendar workspace with day/week/month/
schedule views, theme and reduced-motion preferences, ICS downloads, read-only
subscription links, sign-out, token refresh, and session recovery after reload.

## Bug fixes since earlier Project 2 milestones

- Apply database migrations in order and preserve source-calendar dates instead of
  overwriting them during conversion or event edits.
- Expand saved recurrence consistently with preview across Hijri short months,
  Malayalam day 32/year rollover, and supported date ranges.
- Use optimistic versions to reject stale event updates and prevent deleted events
  from returning through reads, occurrence lists, or exports.
- Apply membership checks to current database state so removed/pending members do
  not retain access; expose self-removal without accepting another caller's ID.
- Return member emails after permission checks and handle missing directory data.
- Rotate refresh credentials, distinguish invalid grants from provider outages,
  support refresh-token revocation, and redact token DTOs in debug representations.
- Handle CalDAV stale ETags, preserve client metadata, and project non-Gregorian
  recurring series as explicit Gregorian dates.

## Known bugs, defects, and missing functionality

No known bugs, defects, or missing functionality within the selected MMF scope
have been reported for this release.

## iPhone verification

**Passed:** a teammate verified two-way CalDAV synchronization on an iPhone.
Changes made on the phone synchronize to Calfinity, and changes made in Calfinity
synchronize back to the phone.

| Client | Result                                         |
| ------ | ---------------------------------------------- |
| iPhone | Passed two-way synchronization with Calfinity. |

## Validation and release links

`./mvnw --batch-mode clean verify` runs unit and integration tests, generates a
JaCoCo report, and enforces the existing coverage gates. Tests use H2 and test
principals; provider HTTP tests use a local mock server. The frontend Selenium
suite adds real-stack coverage with PostgreSQL and Keycloak. None of these tests
establish phone compatibility. See [TEST-PLAN.md](TEST-PLAN.md) for the mapping to
the submitted test document and the [Install Guide](INSTALL_GUIDE.md) for commands.
Use the current [GitHub Actions results](https://github.com/bp4k/calfinity-backend/actions)
for actual outcomes; this document does not invent measurements or claim a live
deployment acceptance run.

[Live backend](https://calfinity-backend-760370691478.us-east1.run.app) |
[Live app](https://calfinity-frontend-760370691478.us-east1.run.app) |
[Project 2 Report](https://bp4k.github.io/calfinity-backend/) |
[Frontend release notes](https://github.com/bp4k/calfinity-frontend/blob/main/RELEASE_NOTES.md)

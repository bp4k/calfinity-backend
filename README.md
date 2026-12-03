# Calfinity Backend

Calfinity is a web-based calendar application for personal and shared calendars,
one-time and recurring events, and events entered in Gregorian, Hijri, or Malayalam
dates. This Spring Boot backend stores source dates in PostgreSQL, converts their
occurrences for Gregorian display, enforces calendar roles, authenticates users
through Keycloak, and provides REST, iCalendar, and CalDAV access for the React
frontend and external calendar clients.

## Project 2 release

- [Live backend (GCP)](https://calfinity-backend-760370691478.us-east1.run.app)
- [Live application (GCP)](https://calfinity-frontend-760370691478.us-east1.run.app)
- [Project 2 Report (GitHub Pages)](https://bp4k.github.io/calfinity-backend/)
- [Release Notes](RELEASE_NOTES.md)
- [Install Guide](INSTALL_GUIDE.md)

The report is a work-in-progress placeholder in [docs/index.md](docs/index.md).
Publish it from `main` / `docs` after this documentation PR is merged; see
[report publishing](INSTALL_GUIDE.md#project-2-report-github-pages). The final report
and device-verification results still need to be completed by the team.

## Current user API

`GET /api/users/me` requires a Keycloak bearer access token and returns
`{"id":"<Keycloak subject>","email":"user@example.com","displayName":"User Name"}`.
The subject is the same user ID used by calendar ownership and membership APIs.
The profile is available on the first valid request; no sign-up step is needed.
Every authenticated `/api/v1/**` or `/api/users/me` request also records the
caller's subject and lowercased email in the `users` table
(`UserProvisioningFilter`, migration `V3__create_users_table.sql`), which is
what makes them invitable by email. If another account already holds that
email, the most recent login keeps it. Missing optional email claims produce `null`. Display names use `name`,
then the available given/family names, then `preferred_username`, then the subject.
Missing or invalid tokens receive HTTP 401. `/api/v1/me` retains its existing
`first_name`, `last_name`, and `email` response for existing clients.

## Prerequisite

Install Java 21 and make it available as `java`. Use the included Maven wrapper;
a separate Maven installation is not required.

## Test and run locally

Run the build and tests:

```sh
./mvnw --batch-mode clean verify
```

Start the application:

```sh
./mvnw spring-boot:run
```

The application listens on the port in `PORT`, defaulting to `8080` when it is
unset. For example:

```sh
PORT=8081 ./mvnw spring-boot:run
```

Google Cloud Run supplies `PORT` at runtime. Google Cloud Build can build the
Maven project using Google Cloud Buildpacks; the GitHub Actions workflow runs
CI only.

## Browser sessions

Login JSON and callback fragments now include an optional `refresh_token` alongside
`access_token`, `token_type`, and `expires_in`. The validated frontend callback
receives credentials after `#`, keeping them out of HTTP request URLs. The frontend
must consume the fragment and remove it from history immediately. Token responses
use `Cache-Control: no-store`. The current frontend keeps an active in-memory
session and mirrors credentials to localStorage for reload recovery; sign-out
clears that saved session. Treat browser storage as sensitive.

`POST /api/v1/session/refresh` accepts `{"refresh_token":"..."}` and returns the
same token shape, including the rotated refresh token. It uses the existing
`common-idp` server client credentials and provider token endpoint; an expired
access token is not required. Invalid grants return 401, malformed bodies 400,
and provider failures 503. No new keys or database migrations are needed.

`POST /api/v1/session/logout` accepts the same body and revokes the refresh token
at the provider's discovered `revocation_endpoint`, returning 204. Missing
revocation support or provider failure returns 503. The frontend clears its local
credentials even when revocation fails. This is application sign-out: existing
access JWTs remain valid until expiry, and the provider's browser SSO cookie may
remain active. It does not sign out other applications.

## Calendar API

The bearer-token-protected endpoints are under `/api/v1/calendars`. The
authenticated JWT `sub` claim is used as the owner/member identifier; clients
cannot choose another user's ID.

| Method and path | Behavior |
| --- | --- |
| `GET /api/v1/calendars` | Lists active calendars owned by or shared with the caller; an empty list is returned when there are none. |
| `GET /api/v1/calendars/{calendarId}` | Reads a calendar the caller owns or has an active membership in; 403 when inaccessible, 404 when missing or deleted. |
| `POST /api/v1/calendars` | Creates a calendar; the creator is returned as `OWNER` and the response carries a `Location` header for the new resource. |
| `PUT /api/v1/calendars/{calendarId}` | Updates name and color; owners and editors may update, viewers may not. |
| `DELETE /api/v1/calendars/{calendarId}` | Soft-deletes a calendar; only its owner may delete it. |

Owned calendars are returned with the `OWNER` role, followed by calendars
shared with the caller at their membership role. Soft-deleted calendars and
revoked (soft-deleted) memberships are excluded. Shared access is read from
active `calendar_memberships` records (status `ACTIVE`; a `PENDING`
invitation grants no access until accepted, so the invitee neither sees the
calendar in the list nor can read or update it). Invitations are created
through the Sharing API below. Duplicate calendar/user
membership rows are prevented by a database constraint.

Deletion is a soft delete: the calendar's `deleted_at` timestamp is set, so
it disappears from reads while memberships are retained. Members receive 403
when attempting a delete; a missing or already-deleted calendar returns 404.

On create and update, names are trimmed and must be non-blank and at most 255
characters, and colors must be `#RRGGBB`; omitting color on create uses
`#4285F4`, while update requires both fields. Only one active personal
calendar is allowed per owner (enforced both in the service and by a partial
unique index); soft-deleted personal calendars do not count against the
limit.

## Permissions

Every role check goes through `CalendarPermissionService`. A user's effective
role is `OWNER` if they own the calendar, otherwise the role of their
`ACTIVE`, non-removed membership. Pending invitees, removed members and
strangers have no role, and nobody has a role on a missing or deleted
calendar. Roles are ranked `OWNER` > `EDITOR` > `VIEWER`, and each includes
everything below it.

| Action | Viewer | Editor | Owner | Check |
| --- | --- | --- | --- | --- |
| View calendar and events | Yes | Yes | Yes | `canViewCalendar`, `requireRole(VIEWER)` |
| Create/edit events | No | Yes | Yes | `canEditCalendar`, `requireRole(EDITOR)` |
| Edit calendar settings (name, color) | No | **Yes** | Yes | `requireRole(EDITOR)` |
| View the member list | No | Yes | Yes | `requireRole(EDITOR)` |
| Manage members (invite, change role, remove others) | No | No | Yes | `canManageMembers`, `requireRole(OWNER)` |
| Delete calendar | No | No | Yes | `requireRole(OWNER)` |

$${\color{red}\textbf{Changed from the 3.5 specification: editors can edit calendar settings (name and color).}}$$

$${\color{red}\textbf{The specification makes this owner-only. Editors deliberately keep the right they already had.}}$$

The `can*` functions return `false` instead of throwing. `requireRole`
returns 401 for a missing user, then 404 for a missing or deleted calendar,
then 403 when the role is too low. Any member may also remove themselves,
which is not a role check; see "Removing a member" below.

## Sharing API

| Method and path | Behavior |
| --- | --- |
| `GET /api/v1/calendars/{calendarId}/members` | Lists who has access to a calendar. Callable by the calendar owner or an active `EDITOR`. |

Like every bearer-protected endpoint it lives under `/api/v1`. The response is
a JSON array of `{"userId","role","status","joinedAt"}`. The owner is always
first (`role` `OWNER`, `status` `ACTIVE`, `joinedAt` is the calendar creation
time), followed by members oldest first. `status` is `ACTIVE`, or `PENDING` for
an invitation not yet accepted (`calendar_memberships.status`, modelled in
`CalendarMembershipEntity` and added by migration
`V2__add_membership_status.sql`; existing rows become `ACTIVE`). Removed
(soft-deleted) members are not listed.

Errors: 401 for a missing or invalid token, 404 when the calendar is missing or
deleted, 403 when the caller is a `VIEWER`, a pending invitee, a removed
member, or not a member at all.

### Invitation inbox and acceptance

`GET /api/v1/invitations` returns only the JWT caller's pending, non-removed
invitations to active calendars, oldest first. Each item is
`{calendarId, calendarName, role, createdAt}`. `createdAt` is the original
membership-row creation time, retained when a removed user is re-invited.
Empty inboxes return `[]`. No email or other user ID is accepted as an identity.

`POST /api/v1/invitations/{calendarId}/accept` needs no request body. It activates
only the caller's invited membership and returns the existing MembershipResponse
`{userId, role, status: ACTIVE, joinedAt}`. The owner's chosen role is preserved.
A repeated acceptance of an already active membership returns 200 unchanged.
Uninvited callers and removed invitations return 404; missing/deleted calendars
return 404; missing/invalid authentication returns 401. Error bodies include
`code: INVITATION_NOT_AVAILABLE` and `message` for authenticated failures.

Pending invitations grant no access. After acceptance, refresh GET
`/api/v1/calendars` and use the existing occurrence/member endpoints according to
the accepted role. Declining remains DELETE
`/api/v1/calendars/{calendarId}/members/{yourUserId}`. A conditional status-only
update cannot clear a revoked invitation's deleted timestamp or overwrite a role
change. No migration or new dependency is required.

### Inviting a member

`POST /api/v1/calendars/{calendarId}/members` with
`{"email":"bob@example.com","role":"EDITOR"}` (`role` is `EDITOR` or
`VIEWER`) invites a user. Only the calendar owner may invite. It returns
**201** with the new membership (`status` `PENDING`). No `Location` header is
sent yet, because there is no single-member endpoint. The email is trimmed
and matched case-insensitively against the `users` table. Only people who
have made at least one authenticated API request can be invited; anyone else
is an unknown email. A previously removed member is re-invited by reusing
their membership row: it is set back to `PENDING` with the new role, and the
original `joinedAt` is kept.

Errors, checked in this order:

| Status | When |
| --- | --- |
| 401 | missing or invalid token |
| 400 | body missing or malformed; email missing, blank, not of the form `a@b`, or over 254 characters; role missing, unknown, or `OWNER` |
| 404 | calendar missing or deleted |
| 403 | caller is not the owner (also hides whether an email is registered) |
| 404 | no known user has that email |
| 400 | the email is the owner's own (self-invite) |
| 409 | the user is already a pending or active member |

### Changing a member's role

`PUT /api/v1/calendars/{calendarId}/members/{memberId}` with
`{"role":"VIEWER"}` changes a member's role. `memberId` is the member's
`userId` as returned by the members list, and `role` is `EDITOR` or `VIEWER`.
Only the calendar owner may change roles. It returns **200** with the
updated membership. A `PENDING` invitation can have its role changed and stays
`PENDING`. Setting the role a member already has succeeds and changes nothing.
Ownership transfer is not supported, so `OWNER` is not an accepted role. The
owner's own role cannot be changed, because the calendar has exactly one
owner.

Errors, checked in this order:

| Status | When |
| --- | --- |
| 401 | missing or invalid token |
| 400 | body missing or malformed; role missing, unknown, or `OWNER` |
| 404 | calendar missing or deleted |
| 403 | caller is not the owner (also hides whether the target is a member) |
| 409 | `memberId` is the owner (would demote the final owner) |
| 404 | `memberId` has no membership, or was removed |

### Removing a member

`DELETE /api/v1/calendars/{calendarId}/members/me` leaves an active membership
or declines a pending invitation using the caller's verified JWT subject. It
returns 204; owners receive 409. This route never accepts a caller-supplied user
ID. `GET /members` also returns nullable `email` for each member, including the
owner, from the local user directory after checking member-list permissions.

`DELETE /api/v1/calendars/{calendarId}/members/{memberId}` removes a member
and returns **204 No Content**. `memberId` is the member's `userId`.

- The **owner** may remove any member. Removing a `PENDING` invitee revokes
  the invitation.
- An **editor or viewer** may remove only themselves: leaving the calendar,
  or declining a pending invitation.
- The **owner** can never be removed, because the calendar has exactly one
  owner.

Removal is a soft delete: `deleted_at` is set and the row is kept, so
re-inviting the person reuses it. A removed member loses access immediately.
Removing the same member twice gets 404 the second time.

Errors, checked in this order:

| Status | When |
| --- | --- |
| 401 | missing or invalid token |
| 404 | calendar missing or deleted |
| 403 | caller is neither the owner nor the member being removed (also hides whether the target is a member) |
| 409 | `memberId` is the owner, including the owner removing themselves |
| 404 | `memberId` has no membership, or it was already removed |

## Recurrence preview

`POST /api/v1/events/recurrence/preview` expands a recurrence rule into its
occurrences **without saving anything**. Any signed-in user may call it. The
spec names `/api/events/...`; the `/api/v1` prefix is needed because only
`/api/v1/**` uses bearer-token authentication.

Gregorian, Umm al-Qura Hijri, and Malayalam (Kollam/Malayali) source dates are supported. All source dates, including recurrence endDate, use the selected sourceSystem.

Example body:

```json
{
  "allDay": false,
  "timeZone": "Asia/Kolkata",
  "sourceSystem": "GREGORIAN",
  "sourceStart": {"year": 2025, "month": 6, "day": 2, "time": "10:00"},
  "sourceEnd":   {"year": 2025, "month": 6, "day": 2, "time": "11:30"},
  "recurrence": {
    "frequency": "SELECTED_DAYS",
    "interval": 1,
    "daysOfWeek": ["MONDAY", "WEDNESDAY"],
    "occurrenceCount": 10,
    "endDate": null
  }
}
```

**`sourceStart` and `sourceEnd` are the start and end of the first occurrence,
not of the recurrence.** Every occurrence lasts as long as the first: the same
local clock time for timed events (10:00 to 11:30 above), and the same number
of days for all-day events. The recurrence ends at `recurrence.occurrenceCount`
or `recurrence.endDate` (inclusive), whichever comes first, and at least one of
them is required. A null `recurrence` gives a single occurrence.

| Frequency | Repeats |
| --- | --- |
| `DAILY` | every `interval` days |
| `WEEKLY` | on `sourceStart`'s weekday, every `interval` weeks |
| `SELECTED_DAYS` | on each day in `daysOfWeek` (required, and must include `sourceStart`'s weekday), every `interval` weeks; weeks run Monday to Sunday |
| `MONTHLY` | on `sourceStart`'s day of the month, every `interval` months |

`daysOfWeek` is only allowed with `SELECTED_DAYS`. The first occurrence is
always `sourceStart` itself.

$${\color{red}\textbf{MONTHLY: a month without the start's day (for example, the 31st in April) is skipped, and does not count towards occurrenceCount.}}$$

All-day occurrences use floating UTC-midnight dates with an exclusive end,
matching saved events and calendar exports.

`time` is `HH:mm` or `HH:mm:ss` (24-hour), required for timed events and
ignored for all-day events and for `endDate`. Timed occurrences keep their
local time across daylight-saving changes. A local time that does not exist
because of daylight saving is moved forward (02:30 becomes 03:30). In every
response, `eventId`, `calendarId`, `title`, `description` and `location` are
`null`, because nothing is saved.

All errors are **400**: missing fields, an unsupported calendar system, an
unknown time zone, an impossible date, a bad or missing time, an end before
its start, an invalid rule, a rule with no end, or too many occurrences.

The most occurrences one preview may produce is set by
`net.bp4k.locationlens.recurrence.max-occurrences` in `application.properties`,
read from the `RECURRENCE_MAX_OCCURRENCES` environment variable (default
**500**). A rule that would produce more is rejected with 400.

## Calendar persistence

Calendar persistence uses Spring Data JPA with PostgreSQL, a straightforward
choice for a new Cloud SQL database. Configure `DATABASE_URL`,
`DATABASE_USERNAME`, and `DATABASE_PASSWORD` in the environment before starting
the application. `DATABASE_URL` must be a PostgreSQL JDBC URL; Cloud Run's
Cloud SQL connection should be configured to make the instance reachable to the
application.

Flyway applies the calendar and membership schema from
`src/main/resources/db/migration`. Calendar deletion is soft deletion, so the
calendar and its memberships remain in the database but are excluded from
normal reads. Active personal calendars are unique per owner.
Hibernate validates the schema at startup instead of creating or modifying
production tables.
# LocationLens
## Command to start and run Docker

```
docker run -p 127.0.0.1:8084:8080 \
  -e KC_BOOTSTRAP_ADMIN_USERNAME=admin \
  -e KC_BOOTSTRAP_ADMIN_PASSWORD=admin \
  -v kcdata:/opt/keycloak/data \
  --name keycloak \
  quay.io/keycloak/keycloak:26.7.4 start-dev
```

1. Go to localhost:8084 in your browser and login with admin/admin.
1. Click on Manage Realms -- Create Realm.
1. Type realm name as `locationlens`.
1. click create
1. Ensure the current realm is locationlens
1. Go to Users -- create a new user. I am using linus, linus@example.com,
Linus Sebastian
1. Click on the Credentials tab -- Set Password, and set a password. Disable
temporary. I used 11111 as a very secure and totally not easy to guess password.
1. Now select Clients, Create client. Name it locationlens, type OIDC (which is
OAuth2)
1. Enable Client authentication, click on next
1. Valid redirect uri: http://localhost:8080/login/oauth2/code/common-idp
1. The client ID is locationlens, client secret is found under credentials tab.

create .env file:
```
IDP_CLIENT_ID=<clientid>
IDP_CLIENT_SECRET=<clientsecret>
IDP_URI=http://localhost:8084/realms/locationlens
```

run:
```
set -a
. .env
set +a
```

now run the app

```
./mvnw spring:run
```

## Event persistence foundation

Flyway migration `V4__create_event_table.sql` adds events linked to existing
calendars. `EventEntity` stores original calendar-system date/time fields,
optional end dates, all-day status, a time-zone ID for timed events, creator,
creation/update timestamps, and a JPA-managed version for optimistic locking.
`ACTIVE` and `DELETED` distinguish live records from soft-deleted events.

`EventRepository` provides calendar-scoped queries that filter by event status
and exclude soft-deleted calendars. These are persistence methods, not an
access-control boundary: the upcoming event service must check the caller's
calendar permissions before using them.

The event table preserves source dates rather than replacing them with Gregorian
dates. Create/read endpoints, calendar conversion, and recurrence behavior are
documented below.

Run `./mvnw --batch-mode verify` to exercise event round trips, migrated table
constraints, deleted-record filtering, and stale-update protection.
## Calendar occurrence display API

GET /api/v1/calendars/{calendarId}/occurrences?start=2026-11-01T00:00:00Z&end=2026-12-01T00:00:00Z
requires a bearer token and calendar access. The positive range is limited to 12
calendar months in UTC. Start is inclusive and end exclusive. Results are ordered
by start and event ID and include events overlapping either range boundary.

StoredEventOccurrenceSource reads active events from EventRepository. Gregorian,
Umm al-Qura Hijri, and Malayalam source dates are converted for display while preserving the
source fields. All-day ends are exclusive UTC-midnight dates; a missing end defaults
to the next day. A timed event without an end is a point event at its start instant.
Timed dates use the event's time zone and Java's standard DST resolution.

Stored source-calendar recurrence rules are expanded for range reads and exports.
Invalid stored date/time-zone fields return 422.

### Calendar conversion

`CalendarConversionService` selects a Spring-managed `CalendarConverter` strategy
for `GREGORIAN`, `HIJRI`, or `MALAYALAM`. Conversion preserves the original
source date and optional local clock time; it does not apply a time zone. The
event service applies the event zone only after conversion. Unsupported dates and
years are rejected instead of approximated.

Hijri uses the JDK's `HijrahDate` Umm al-Qura data and its supported range.
Malayalam uses Time4J 5.9.4's `HinduRule.MALAYALI` variant. The API uses the
current Kollam year and numbers Chingam as month 1 through Karkidakam as month 12;
the converter translates these to Time4J's rasi and year numbering. The variant
uses Time4J's default reference location and algorithm, and can differ by one
day from printed Kerala almanacs. Its supported range is determined by Time4J.
For example, the variant maps Kollam 1202 Chingam 1 to 2026-08-18.

Malayalam dates can have day 32. Migration `V7__allow_malayalam_day_32.sql`
widens the storage checks; each converter still validates the actual calendar
date. Gregorian event requests retain their existing year range of 1–9999.

`CalendarConversionMcdcTest` covers strategy selection and Malayalam month/year
boundaries. `EventCalendarConversionMcdcTest` documents and tests independent
condition pairs for recurrence, date ordering, year limits, and timezone guards;
short-circuited conditions are identified as masked.

## Event create and read API

- `GET /api/v1/calendars/{calendarId}/events` returns active stored event definitions,
  not expanded occurrences. Owners and active editors/viewers may read them.
- `GET /api/v1/events/{eventId}` reads one active event after checking calendar access.
- `POST /api/v1/events` creates an event for an owner or active editor. Returns 201,
  the event with its initial `version`, and a `Location` header for the single-event URL.

Requests use the task-sheet fields: `calendarId`, `title`, optional `description`
and `location`, `allDay`, `sourceSystem`, `sourceStart`, optional `sourceEnd`, and
`timeZone` for timed events. Source dates contain numeric `year`, `month`, `day`,
and a local `time` string for timed events. The creator always comes from the JWT.

One-time events can use Gregorian, Hijri, or Malayalam source dates. All three source calendars also support recurring series; rules advance source months for monthly recurrence and actual days/weeks for the other frequencies. Optional end dates are supported. All-day ends
are exclusive; without an end, occurrence display uses one day. Timed ends must
follow the start instant. Nonexistent and ambiguous daylight-saving times are
rejected so a save cannot silently shift the requested local time.

Validation errors return `{code, message, fieldErrors}` with `code: INVALID_EVENT`.
Missing/invalid authentication returns 401, insufficient calendar permissions 403,
and missing/deleted calendars or events 404. Pending and removed memberships grant
no access. Permission checks run again for every request.

`PUT /api/v1/events/{eventId}` replaces the editable fields of an existing event or whole recurring series. Supply the same event fields as creation plus the current
`version` returned by reads. Owners and active editors may update; viewers may not.
The event stays in its current calendar, and its ID, creator, and creation timestamp
are preserved. Timed/all-day validation is shared with creation. Missing/negative
versions return 400; stale versions and concurrent writes return 409 with
`code: EVENT_CONFLICT`. Reload the event before retrying a stale edit. Deleted
events/calendars return 404. Editing may change the source system and replaces
the source dates with those supplied in the request.

`DELETE /api/v1/events/{eventId}` lets an owner or active editor soft-delete an
event and returns 204 with no body. Viewers, pending/removed members, and strangers
receive 403; unauthenticated callers receive 401. Missing or already-deleted events
and events in deleted calendars return 404. The stored row is retained with status
`DELETED`, and normal event reads, occurrences, and calendar exports exclude it.
A stale edit cannot restore it. Concurrent writes use the existing optimistic-lock
409 response. There are no external-provider mappings to remove yet.

The event controller tests cover test-plan BB-06 (delete then reload) for timed
and all-day events, including absent occurrences/exports, plus deletion permissions
and unchanged storage after denied requests.

## Saved recurrence contract

Create/update event requests now accept the existing typed `RecurrenceRuleDto`:
`frequency` (`DAILY`, `WEEKLY`, `SELECTED_DAYS`, `MONTHLY`), positive `interval`,
optional `daysOfWeek`, and `occurrenceCount` and/or `endDate`. End dates are
inclusive; counts include the first occurrence. If both limits are provided, the
earlier limit wins, matching preview. Selected days must include the start's
weekday. Monthly rules skip unavailable dates. The existing maximum (500 by
default) applies to each entire series, not separately to each calendar range.
Invalid rules return 400 with `fieldErrors.recurrence` before any write.

GET event responses include `recurrence` (null for a one-time event). PUT replaces
the entire series; omitting/nulling recurrence makes it one-time. DELETE removes
the whole series. Range reads expand saved rules, preserve source dates and local
clock times, and filter overlapping occurrences. All instances retain the parent
`eventId`; use `eventId` plus `gregorianStart` for a frontend occurrence key (the
current display already does this). Responses also expose `recurring`. ICS exports
use distinct stable UIDs per recurring source date; one-time UIDs are unchanged.

All-day ends are exclusive UTC-midnight floating dates in both saved occurrences
and preview. For preview compatibility, equal all-day start/end still previews one
day; event saves require an explicitly supplied all-day end to be later. Preview
still requires its existing timeZone/sourceEnd fields, while saves retain optional
ends. Later DST gaps move both timed endpoints forward together; ambiguous later
starts use Java's earlier offset. The first occurrence still uses event validation.

Migration `V6__add_event_recurrence.sql` adds a nullable JSON-text column.
**Merge/deploy subscription PR #24's V5 migration
before this V6 migration**; V5 is already reserved in that open PR. Existing events
remain one-time. Hijri and Malayalam recurrence use the same limits and source-calendar end dates as preview.

## Calendar publishing groundwork for CalDAV

GET /api/v1/calendars/{calendarId}/calendar.ics?start=2026-12-01T00:00:00Z&end=2027-01-01T00:00:00Z
exports the requested range as UTF-8 text/calendar. It uses the same bearer
authentication, calendar permissions, range validation, and event conversion as
the occurrence endpoint. Responses are private and must not be cached.

Exports use stable event IDs, UTC timed values, date-only all-day values with
exclusive ends, escaped text, CRLF, and UTF-8-aware 75-octet line folding.
Exports include one-time events and expanded saved recurrence. Read-only
subscriptions and the separate CalDAV protocol are implemented; external-device
acceptance remains pending as listed in the Release Notes.
Standards: https://www.rfc-editor.org/rfc/rfc5545 and https://www.rfc-editor.org/rfc/rfc4791.


## Two-way CalDAV

The CalDAV endpoint is `/caldav/`, discovered through `/.well-known/caldav`.
It exposes existing owned and active shared calendars, with the same viewer/editor/
owner event permissions as REST. Calendar creation, settings, and sharing stay in
the web application. Google Calendar integration is outside scope.

Use the frontend's **Connect a calendar app** panel to generate one app password
per device. `GET/POST /api/v1/caldav-credentials` list/create credentials;
`DELETE /api/v1/caldav-credentials/{id}` revokes only the caller's credential.
The generated ID is the CalDAV username, and the random password is returned once.
Only its SHA-256 hash is stored. Credentials use HTTP Basic on CalDAV routes only;
phone connections must use HTTPS. Browser JWTs and identity-provider passwords
are not device credentials. Revocation blocks subsequent requests, without
removing copies already downloaded to a phone.

The server supports OPTIONS, PROPFIND (Depth 0/1), calendar-query and
calendar-multiget REPORT, GET/HEAD, PUT, and DELETE. Collections advertise only
VEVENT and the supported reports. Clients compare stable ETags/collection tags;
RFC 6578 sync tokens are not advertised. GET supports If-None-Match. Updating or
deleting an existing event requires If-Match; stale writes return 412 and absent
conditions return 428. Creates may use If-None-Match: *. Resource creation returns
201 and Location; clients must GET the normalized representation for its ETag.

Migration V8 adds app-password records and stable resource/UID mappings. Existing
web-created events use `{eventId}.ics` and `{eventId}@calfinity`; phone-created
objects keep the client's filename and UID. Both routes modify the same events.
Soft-deleted events disappear from listings, allowing client-side deletion detection.
Calendar-level write locks serialize CalDAV resource/metadata changes; existing
optimistic event locking detects concurrent REST edits. iCal4j parses iCalendar
instead of a custom line parser. Size limits and XXE-disabled XML parsing apply.

Supported writes match the existing event model: Gregorian timed/all-day events,
optional ends, and bounded daily/weekly/selected-weekday/monthly series. Counts
include the first event and UNTIL is inclusive. Selected weekdays include the
starting weekday. The configured maximum (500 by default) applies to the entire
series. Unbounded rules, recurrence exceptions/single-instance edits, arbitrary
RRULE selectors, scheduling, and tasks are rejected rather than silently changed.
Converted non-Gregorian events are displayed at their Gregorian dates. Metadata
edits preserve the original source calendar/dates; changing their dates or adding
recurrence through a phone is rejected. Their metadata updates require conversion
PR #27's EventService changes. Floating times use UTC; named zones must be supported Java/IANA zone IDs.
iCalendar uses second precision. Extra device properties and alarms are retained
when a web edit changes the supported fields. Calendar write operations through
CalDAV do not create event invitations or send scheduling messages.

Deploy the backend with V8 before deploying the frontend setup panel. Apply conversion PR #27's V7 migration before V8. Route
`/caldav/**` and `/.well-known/caldav` to the backend, preserving Authorization,
Depth, If-Match/If-None-Match and WebDAV methods. CalDAV is stateless and needs no
background sync job; clients choose refresh timing. Vite proxies these paths in
local development, but a phone needs a reachable HTTPS server.

Apple setup: add an Other/CalDAV account and use the displayed server and generated
credentials. Android setup: use DAVx5 URL/username login, then select the discovered
calendars for synchronization with the Android calendar app. Device setup guides:
https://support.apple.com/en-ie/guide/iphone/ipha0d932e96/26/ios/26 and
https://manual.davx5.com/accounts_collections.html.

The submitted testing document excludes third-party synchronization. Added tests
cover credential ownership/revocation, discovery, CRUD in both directions, stale
ETags, viewer/editor/removed/deleted access, recurrence/date round trips, range
queries, XML safety, payload limits, and preservation of device metadata. Run
`./mvnw --batch-mode clean verify`. Before claiming device compatibility, verify
on both iPhone Apple Calendar and Android DAVx5: discovery, web-to-phone and
phone-to-web create/edit/delete, whole-series edits, read-only membership, stale
writes, and revoked app passwords. Actual device verification remains a manual step.
Protocol references: https://www.rfc-editor.org/rfc/rfc4791 and
https://www.rfc-editor.org/rfc/rfc6764.

## Non-Gregorian recurrence and web editor

Preview, create/update validation, saved occurrence reads, ICS exports, and subscription
feeds now share source-calendar recurrence expansion for Gregorian, Hijri (Umm al-Qura),
and Malayalam (Time4J Malayali, current Kollam year, Chingam-first month numbers).
Original source fields and rules stay stored. Preview/source occurrence responses keep
`sourceSystem` and each occurrence's original-calendar `sourceDate` alongside its
Gregorian start/end. The frontend's matching non-Gregorian editor change must deploy
after this backend change. No new migration is required.

Daily and weekly intervals use actual elapsed calendar days/weeks; selected weekdays
use the actual converted weekday, including the start's weekday. Monthly rules advance
source month numbers and retain the original day. A target month lacking that day is
skipped, not clamped, and does not count. A Hijri day-30 series resumes on day 30 in
later valid months; Malayalam day 32 and Kollam year rollover are supported. This
matches saved Gregorian skip semantics; the older standalone MonthlyHijriRecurrence
helper is not the saved-series engine. Counts include the initial event. Source until
dates are inclusive, and when both limits are supplied the earlier wins.

The existing configured series cap applies to the entire series. Invalid source dates,
invalid rules, or rules running outside the variant's supported years are 400 validation
errors, not approximate dates or unbounded generation. Saved validation reports
`fieldErrors.recurrence`. Invalid stored recurrence remains 422. All-day ends are
exclusive UTC-midnight floating dates. Timed occurrences preserve local clock time
and the first occurrence's wall-clock duration, with existing DST gap/overlap behavior.
Preview accepts the same microsecond clock precision as event saves.

CalDAV projects bounded non-Gregorian series as a VEVENT with explicit Gregorian
RDATEs, not a Gregorian RRULE and not just the first occurrence. Date/metadata edits
to these recurring resources are rejected through CalDAV; edit them as whole series
in the web application. CalDAV DELETE still removes the whole event/series under
the existing permissions and ETag rules. One-time non-Gregorian metadata editing
retains its existing behavior. Real phone interoperability remains a manual check.

Tests compare preview with persisted range reads for timed/all-day series in both
source systems; cover count/until/interval, actual weekdays, Hijri short months and
supported-year bounds, Malayalam day 32/year rollover, DST, microseconds, exports,
editing/stale versions, deletion, and CalDAV projection. Java 21 `./mvnw --batch-mode
clean verify` retains the existing coverage gates. Tests use H2 and mocked JWTs;
a real PostgreSQL/Keycloak and iPhone/Android verification is still required.

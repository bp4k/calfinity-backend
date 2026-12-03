# Project 2 test plan coverage

Use `./mvnw --batch-mode clean verify` in the backend and `npm ci` followed by
`npm test` in the frontend. Backend tests use an isolated H2 database and test
principals. Frontend tests use Vitest, React Testing Library, and simulated API
responses. The [Selenium system suite](https://github.com/bp4k/calfinity-frontend/blob/main/tests/system/test_calfinity.py)
runs against the real frontend, Spring Boot API, PostgreSQL, and a dedicated
Keycloak realm. See the frontend's [local setup](https://github.com/bp4k/calfinity-frontend/blob/main/LOCALDEV.md#project-2-browser-tests)
for the run command. JaCoCo reports current backend coverage in
`target/site/jacoco/index.html`.

| Plan cases | Automated coverage |
| --- | --- |
| BB-01, BB-02 | Selenium submits valid and invalid credentials to the local Keycloak realm and checks access to the owned calendar or the sign-in error. Frontend `App.test.tsx` covers the callbacks. |
| BB-03–BB-06 | Selenium creates, reloads, edits, and deletes the April 5 event and verifies the displayed times or the event's absence. Frontend `CalendarEventCreation.test.tsx` and backend `EventControllerTest` provide component and API coverage. |
| BB-07–BB-09 | Frontend `EventEditor.test.tsx` checks blank title, reversed times, and equal times. Backend `EventControllerTest.rejectsInvalidFieldsWithoutPersisting` checks the server's validation and unchanged storage. |
| BB-10, BB-11, BB-19 | Backend `EventControllerTest` covers stored weekly and daily recurrence, including inclusive end dates. Frontend `EventEditor.test.tsx` covers rejecting an end date before the first occurrence. |
| BB-12–BB-14 | `InvitationControllerTest` tests access after invitation acceptance. `EventControllerTest.currentMembershipControlsCreateAndRead` and `updateChecksCurrentMembershipAndRejectedUpdatesLeaveStorageUnchanged` cover viewer and unshared access at the API boundary. |
| BB-15, BB-20 | Hebrew calendar display switching is unavailable. Related tests in `CalendarConversionEventBlackBoxTest` verify Gregorian occurrence timestamps for supported Hijri and Malayalam source dates. |
| BB-16, BB-17 | Frontend `EventEditor.test.tsx` and `CalendarWorkspace.test.tsx` cover network save failure without a success callback and calendar-load failure with retry. |
| BB-18 | Selenium measures five browser reloads until all 100 database-backed events render, with a two-second limit on each load. `EventControllerTest` and `CalendarWorkspace.test.tsx` also time the API and UI separately. |
| WB-01–WB-04, WB-11–WB-13 | `EventControllerTest` covers valid and invalid validation branches, persistence on creation, unchanged storage on denied updates, and no insert on invalid creation. |
| WB-05, WB-06 | `GregorianRecurrenceTest.untilIsInclusive` and `RecurrenceServiceTest.endDateBeforeStartIsBadRequest` cover recurrence bounds. |
| WB-07–WB-09 | `CalendarPermissionServiceTest.roleMatrix` checks the owner, viewer, and nonmember paths. |
| WB-10, WB-14 | Hebrew conversion is unavailable. `CalendarConversionBlackBoxTest` checks round trips and known dates for supported calendar systems. |

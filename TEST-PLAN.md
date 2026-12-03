# Project 2 test plan coverage

Use `./mvnw --batch-mode clean verify` in the backend and `npm ci` followed by
`npm test` in the frontend. Backend tests use an isolated H2 database and test
principals. Frontend tests use Vitest, React Testing Library, and simulated API
responses. JaCoCo reports current backend coverage in
`target/site/jacoco/index.html`.

| Plan cases | Automated coverage |
| --- | --- |
| BB-01, BB-02 | Frontend `App.test.tsx` covers successful and rejected sign-in callbacks. Checking real username and password handling requires a test identity provider and accounts. |
| BB-03–BB-06 | Frontend `CalendarEventCreation.test.tsx` exercises create, reload, edit, and delete. Backend `EventControllerTest` checks persisted create, update, and delete through the API. The component tests use simulated responses and do not run a Selenium session against the backend. |
| BB-07–BB-09 | Frontend `EventEditor.test.tsx` checks blank title, reversed times, and equal times. Backend `EventControllerTest.rejectsInvalidFieldsWithoutPersisting` checks the server's validation and unchanged storage. |
| BB-10, BB-11, BB-19 | Backend `EventControllerTest` covers stored weekly and daily recurrence, including inclusive end dates. Frontend `EventEditor.test.tsx` covers rejecting an end date before the first occurrence. |
| BB-12–BB-14 | `InvitationControllerTest` tests access after invitation acceptance. `EventControllerTest.currentMembershipControlsCreateAndRead` and `updateChecksCurrentMembershipAndRejectedUpdatesLeaveStorageUnchanged` cover viewer and unshared access at the API boundary. |
| BB-15, BB-20 | Hebrew calendar display switching is unavailable. Related tests in `CalendarConversionEventBlackBoxTest` verify Gregorian occurrence timestamps for supported Hijri and Malayalam source dates. |
| BB-16, BB-17 | Frontend `EventEditor.test.tsx` and `CalendarWorkspace.test.tsx` cover network save failure without a success callback and calendar-load failure with retry. |
| BB-18 | `EventControllerTest` measures five occurrence requests over 100 stored events. Frontend `CalendarWorkspace.test.tsx` measures five renders using 100 returned occurrences. The plan's combined browser-to-database measurement remains a separate system test. |
| WB-01–WB-04, WB-11–WB-13 | `EventControllerTest` covers valid and invalid validation branches, persistence on creation, unchanged storage on denied updates, and no insert on invalid creation. |
| WB-05, WB-06 | `GregorianRecurrenceTest.untilIsInclusive` and `RecurrenceServiceTest.endDateBeforeStartIsBadRequest` cover recurrence bounds. |
| WB-07–WB-09 | `CalendarPermissionServiceTest.roleMatrix` checks the owner, viewer, and nonmember paths. |
| WB-10, WB-14 | Hebrew conversion is unavailable. `CalendarConversionBlackBoxTest` checks round trips and known dates for supported calendar systems. |

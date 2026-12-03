# Install Guide - Calfinity Backend

Commands below use Bash (Git Bash on Windows, or a Linux/macOS terminal). For
PowerShell, use `.\mvnw.cmd` in place of `./mvnw`. Run commands from the backend
checkout unless another directory is shown.

## Prerequisites

- Git and a Java **21 JDK** available as `java`. The Maven wrapper downloads its
  configured Maven version; a separate Maven installation is not required.
- PostgreSQL. The local setup uses PostgreSQL **17** in Docker; production uses
  Cloud SQL for PostgreSQL. Use an empty database on first installation.
- A reachable Keycloak OpenID Connect provider; the local helper uses **26.7.4**.
- For the full local stack: Docker with a running daemon, Node.js **22**, npm,
  Bash, curl, and Python 3, plus the frontend checkout.
- For deployment: Google Cloud CLI and project access to Cloud Run, Cloud Build,
  Artifact Registry, Cloud SQL, and Secret Manager.
- Hardware: a 64-bit machine capable of running the JDK and services. No minimum
  has been benchmarked; allow roughly 8 GB RAM and 10 GB free disk for the local
  Docker stack and caches. Keep ports 8080, 8084, 5432, and frontend 5173 available.

## Dependencies

The Maven wrapper resolves dependencies from `pom.xml`: Spring Boot **4.1.1**
(Web MVC, Security/OAuth2, JPA, and Flyway), the PostgreSQL JDBC driver, Cloud SQL
socket factory, Time4J **5.9.4**, and iCal4j **4.4.0**. Tests include H2 and Spring
Security/Web MVC test support. These Java libraries do not need manual installation.
PostgreSQL and Keycloak must be running for the application, but the automated
backend tests use isolated test configuration and do not require a live provider.
The current implementation uses PostgreSQL/JPA, not the MongoDB from early plans.

## Download

```bash
git clone https://github.com/bp4k/calfinity-backend.git
git clone https://github.com/bp4k/calfinity-frontend.git
cd calfinity-backend
```

The frontend checkout requires GitHub access. Keep both repositories next to each
other if using the existing full-stack helper.

## Build

```bash
./mvnw --batch-mode clean verify
```

This compiles, runs tests, packages the executable application, and checks coverage.
The executable application JAR is generated in `target/`. Coverage is at
`target/site/jacoco/index.html`.
Generated `target/` output must not be committed.

## Installation and configuration

Create a PostgreSQL database and database user, then configure a Keycloak realm and
a confidential OIDC client with Standard Flow enabled. Allow the backend callback
`http://localhost:8080/login/oauth2/code/common-idp`; when using the frontend's
local proxy, also allow `http://localhost:5173/login/oauth2/code/common-idp`.
Request the `openid`, `profile`, and `email` scopes. The client needs refresh-token
support; production revocation uses the provider's discovered revocation endpoint.

Set these environment variables before starting the app:

| Variable                     | Required    | Purpose / local example                                                                                         |
| ---------------------------- | ----------- | --------------------------------------------------------------------------------------------------------------- |
| `DATABASE_URL`               | Yes         | JDBC URL such as `jdbc:postgresql://localhost:5432/calfinity`.                                                  |
| `DATABASE_USERNAME`          | Yes         | Database user's name.                                                                                           |
| `DATABASE_PASSWORD`          | Yes, secret | Database user's password; load privately.                                                                       |
| `IDP_URI`                    | Yes         | Realm issuer, such as `http://localhost:8084/realms/calfinity`; must be reachable from the backend and browser. |
| `IDP_CLIENT_ID`              | Yes         | The Keycloak confidential client ID.                                                                            |
| `IDP_CLIENT_SECRET`          | Yes, secret | Its client secret; load privately.                                                                              |
| `VALID_REDIRECTS`            | Yes         | Exact frontend callback allow-list, comma-separated; locally `http://localhost:5173/auth/callback`.             |
| `PORT`                       | No          | HTTP port; defaults to 8080. Cloud Run sets it.                                                                 |
| `RECURRENCE_MAX_OCCURRENCES` | No          | Positive whole-series/preview cap; defaults to 500.                                                             |

For local Bash sessions, put values in a private, ignored `.env` file. Use real
locally generated values, not credentials from a screenshot or another deployment.
Spring Boot does not automatically load that file:

```bash
set -a
source .env
set +a
```

Alternatively, the frontend helper generates an ignored `.local-run/backend.env`.
Do not store production credentials in either repository. Use environment variables
or **Google Secret Manager** for database passwords and the OIDC client secret.
Do not commit API keys, app passwords, tokens, service-account JSON, private keys,
or credential-bearing subscription links. Use your authorized `gcloud` account or
workload identity instead of adding a service-account key to source control. Keep
logs and screenshots free of credentials. For production, reduce the default
Spring Security TRACE logging through environment configuration.

Flyway applies `src/main/resources/db/migration/` on startup; Hibernate validates
the resulting schema. Do not edit applied migrations or bypass validation to fix
an older database. `target/` is created during the build. No writable application
upload directory is required; persistent application data belongs in PostgreSQL.

## Run locally

After loading the variables and starting PostgreSQL and Keycloak:

```bash
java -jar target/*.jar
```

After a clean build, `target/*.jar` matches the single executable JAR.
For development, `./mvnw spring-boot:run` is equivalent. Open
http://localhost:8080 for the backend root; it is not the calendar UI. Open the
frontend at http://localhost:5173 after starting it. A request to `/api/v1/calendars`
without a bearer token should return 401.

To automate local database/provider setup and both application processes:

```bash
cd ../calfinity-frontend
./LOCAL_RUN.sh run
```

See the frontend [local guide](https://github.com/bp4k/calfinity-frontend/blob/main/LOCALDEV.md)
for setup and local-only test accounts. It stores Docker data in named volumes;
`stop` retains that data. Use its destructive `clean` command only when you intend
to erase the local database and provider state.

## GCP deployment

Live backend: https://calfinity-backend-760370691478.us-east1.run.app

The GitHub backend workflow runs Maven verification. It does not deploy Cloud Run.
An authorized maintainer can deploy from source with Google Cloud Build/buildpacks.
Before deploying, create the database, configure a production Keycloak client and
HTTPS callback URLs, and store the two passwords in Secret Manager. The runtime
service account needs access to those secret versions and the Cloud SQL instance;
use the appropriate Cloud SQL Client and Secret Manager Secret Accessor permissions.
The build/deploy identity also needs the permissions required by source deployment.

Example for an already configured GCP project (replace all identifiers):

```bash
gcloud auth login
export GCP_PROJECT_ID=YOUR_PROJECT_ID
export CLOUD_SQL_CONNECTION=YOUR_PROJECT_ID:us-east1:YOUR_INSTANCE
export DATABASE_URL="jdbc:postgresql:///calfinity?cloudSqlInstance=${CLOUD_SQL_CONNECTION}&socketFactory=com.google.cloud.sql.postgres.SocketFactory"
export DATABASE_USERNAME=YOUR_DATABASE_USER
export IDP_URI=https://YOUR-IDP/realms/calfinity
export IDP_CLIENT_ID=YOUR_BACKEND_CLIENT
export VALID_REDIRECTS=https://YOUR-FRONTEND.run.app/auth/callback
export RUNTIME_SERVICE_ACCOUNT=YOUR_RUNTIME_ACCOUNT@YOUR_PROJECT_ID.iam.gserviceaccount.com

gcloud run deploy calfinity-backend \
  --source . --project "$GCP_PROJECT_ID" --region us-east1 \
  --service-account="$RUNTIME_SERVICE_ACCOUNT" \
  --add-cloudsql-instances="$CLOUD_SQL_CONNECTION" \
  --set-env-vars="DATABASE_URL=$DATABASE_URL,DATABASE_USERNAME=$DATABASE_USERNAME,IDP_URI=$IDP_URI,IDP_CLIENT_ID=$IDP_CLIENT_ID,VALID_REDIRECTS=$VALID_REDIRECTS,LOGGING_LEVEL_ORG_SPRINGFRAMEWORK_SECURITY=INFO" \
  --set-secrets="DATABASE_PASSWORD=calfinity-db-password:latest,IDP_CLIENT_SECRET=calfinity-idp-secret:latest" \
  --allow-unauthenticated
```

The secret names above are placeholders for secrets you create; their values are
never placed in the command or committed. Keep the JDBC URL password-free. If your
network uses private IP, configure the appropriate Cloud Run VPC connectivity.
For multiple comma-separated redirect URLs, use an environment file outside the
repo or the gcloud alternate-delimiter syntax rather than the single-URL example.
Cloud Run supplies `PORT`; the app honors forwarded HTTPS headers.

Allow public service invocation so OAuth and CalDAV discovery can reach the app;
REST data still requires JWT authentication and CalDAV requires app credentials.
Preserve `/api/**`, `/oauth2/**`, `/login/oauth2/**`, `/caldav/**`, and
`/.well-known/caldav` if placing a proxy in front. Do not strip WebDAV methods,
Authorization, Depth, or conditional headers. Run Flyway before depending on new
schema-backed features, then verify sign-in, event CRUD, roles, exports, and session
refresh. iPhone two-way sync is confirmed by a teammate; Android/DAVx5 and the
remaining device checks still need the release checklist.

References: [Cloud Run deployment flags](https://docs.cloud.google.com/sdk/gcloud/reference/run/deploy)
and [Cloud SQL Java connection setup](https://docs.cloud.google.com/sql/docs/postgres/connect-run).

## Project 2 Report (GitHub Pages)

The shared report URL is https://bp4k.github.io/calfinity-backend/. The editable
placeholder is [docs/index.md](docs/index.md); it contains navigation and section
prompts, not a completed report. Do not submit the placeholder as the final report.

After merging this PR, an administrator should open **Settings > Pages**, choose
**Deploy from a branch**, select **main** and **/docs**, and save. Once the Pages
build succeeds, verify the report URL in a signed-out browser so the instruction
team can access it. If Pages was already configured to these values, no reset is
needed. Future merged edits to `docs/index.md` update the same URL.

The assignment requires roughly 12-15 pages of team-written content, captioned
figures/tables, exact code evidence, and an Agentic AI Workflow Report link. The
team must supply its own analysis, reflections, contribution claims, and measured
results. The report records confirmed iPhone two-way sync, with Android/DAVx5
and the remaining device checks still marked **PENDING**. See the
[Release Notes](RELEASE_NOTES.md#pending-device-verification---fill-in-before-final-release).

Reference: [GitHub Pages branch publishing](https://docs.github.com/en/pages/getting-started-with-github-pages/configuring-a-publishing-source-for-your-github-pages-site).

## Troubleshooting

| Problem                                                     | What to check                                                                                                                              |
| ----------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------ |
| Wrapper cannot download Maven                               | Check internet access to Maven Central; rerun a transient download failure. This happens before tests start.                               |
| Wrong Java / unsupported class version                      | Use Java 21 and check `JAVA_HOME` and `java -version`.                                                                                     |
| Missing environment placeholder                             | Load all required variables before launching; a local `.env` is not loaded automatically.                                                  |
| Database connection / Cloud SQL startup error               | Use a PostgreSQL JDBC URL, verify credentials, database existence, instance connection name, IAM, and network reachability.                |
| Flyway checksum or schema error                             | Check ordered migrations against the existing database; back up data and investigate. Do not delete production data or disable validation. |
| `invalid_client`, issuer discovery error, or failed refresh | Verify the reachable realm issuer, confidential-client secret, refresh grant, and the registered callback.                                 |
| Login rejects the target                                    | Match `VALID_REDIRECTS` to the frontend callback exactly, including scheme, host, port, and path.                                          |
| 403 on calendar/event request                               | Check the user's active membership and role; pending or removed members have no event access.                                              |
| CalDAV 401 / 412 / 428                                      | Use generated device credentials for 401; reload before retrying stale 412 writes, and supply required If-Match conditions for 428.        |
| Cloud Run starts but login or phone sync fails              | Check the HTTPS issuer/callback, preserved proxy routes/headers, and the backend URL rather than the frontend URL.                         |
| Report URL returns 404                                      | Confirm the documentation PR is merged, Pages uses `main` / `docs`, and its build succeeded.                                               |

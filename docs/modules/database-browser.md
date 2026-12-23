# Database Browser

Phase 4 module for browsing project databases safely.

## What it does
- Lists projects/databases/tables and shows table schema/row counts using existing `DatabaseManager`.
- Runs guarded read-only SQL queries by default; optional write queries require write permission and still pass through `SqlGuard` and `DatabaseManager`.
- Saves reusable query templates per project in app-private JSON storage (no SQL used for module state).

## API
All endpoints require authentication and go through `ZeroTrustPipeline`.

- `GET /api/v1/modules/dbbrowser` — module limits/info (`system.read`)
- `GET /api/v1/modules/dbbrowser/{projectId}/databases` — list databases (`system.read`)
- `GET /api/v1/modules/dbbrowser/{projectId}/databases/{db}/tables` — list tables (`system.read`)
- `GET /api/v1/modules/dbbrowser/{projectId}/databases/{db}/tables/{table}` — table schema (`system.read`)
- `POST /api/v1/modules/dbbrowser/{projectId}/databases/{db}/query` — run guarded query (`system.read` for read-only, `system.write` for writes)
- `GET /api/v1/modules/dbbrowser/{projectId}/saved-queries` — list saved queries (`system.read`)
- `POST /api/v1/modules/dbbrowser/{projectId}/saved-queries` — save query (`system.write`)
- `DELETE /api/v1/modules/dbbrowser/{projectId}/saved-queries/{id}` — delete saved query (`system.write`)

Existing database create/delete/import/export/raw endpoints remain in the Data API and are reused, not duplicated.

## Security
- No `/admin` routes; module API is only under `/api/v1/modules/dbbrowser/*`.
- Project access is enforced via `DataApi.requireProjectAccess`.
- SQL is validated by `DbBrowserPolicy`/`SqlGuard` before execution.
- Read-only mode rejects write statements; writes require `system.write`.
- Query results are returned with `Cache-Control: no-store`.
- Saved query IDs/names/SQL are bounded and sanitized.

## Storage
- `files/modules/db-browser-queries.json`

## Tests
- `DbBrowserPolicyTest`
- `DbBrowserStoreTest`

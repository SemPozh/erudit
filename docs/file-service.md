# File service (task 103)

`erudit-file` owns its PostgreSQL metadata and MinIO objects. Start the stack with
`docker compose up --build -d --wait`. Only Gateway exposes the file HTTP API;
file-service, file-postgres and MinIO have no published host ports. MinIO is built
from the official `RELEASE.2025-10-15T17-29-55Z` source because its former binary
registries no longer support anonymous pulls. The first source build takes longer;
subsequent builds reuse Docker layers.

Gateway Swagger includes the service-owned contract. Authenticate with a Bearer
token, then use:

* `POST /api/v1/files`: multipart `file`; optional UUID `Idempotency-Key`.
* `GET /api/v1/files/{id}`: streamed download.
* `GET /api/v1/files/{id}/metadata`: owner-checked metadata and download URL.
* `DELETE /api/v1/files/{id}`: owner-checked, idempotent deletion.

Gateway derives `X-User-Id` from the verified JWT. Metadata and downloads are
owner-only in this initial API. Reusing an upload key with different bytes,
name or MIME returns 409. File IDs are never reused after deletion. The maximum
file size is 50 MiB; PNG, JPEG, MPEG audio, MP4 and PDF require matching signatures.
Names are normalized and SHA-256 is calculated while spooling to a temporary
file. Multipart data is spooled to disk, and Gateway forwards bounded chunks;
neither layer joins an entire file in heap. Download streams close with the HTTP
resource. Temporary files are removed after each attempt.

## Failure recovery

Metadata transitions `STAGING -> STORED -> DELETING -> DELETED`. Metadata is
reserved before object upload. The transition to STORED and FileStored Outbox
entry commit in one local SQL transaction after successful object storage.
Deletion first hides metadata, then removes the object, then atomically records
DELETED and FileDeleted. A repeated delete does not create another event.

SQL and object storage have no shared transaction. A bounded reconciliation poll
cleans interrupted STAGING operations and completes DELETING operations older
than 15 minutes. SDK calls time out after two minutes. Failed cleanup keeps its
state for a later poll. An upload whose final SQL transaction fails cannot become
visible or publish FileStored; its orphan is reclaimed. Kafka outages retain the
committed Outbox entry. Events contain IDs, MIME and size, without file bytes,
filenames or credentials.

Run `./gradlew :services:erudit-file:check` for framework-free use-case tests,
ArchUnit, HTTP/storage PostgreSQL + MinIO tests, transaction rollback checks and
a real Kafka FileStored/FileDeleted round trip. The MinIO test image uses the
same source Dockerfile as Compose. Gateway tests additionally cover trusted user
context and incremental upload limits.

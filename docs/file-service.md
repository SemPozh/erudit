# Файловый сервис ЛР4

`erudit-file` владеет собственной PostgreSQL и приватным bucket MinIO. Клиенты
обращаются только к Gateway: POST multipart `/api/v1/files`, GET `/{id}`,
GET `/{id}/metadata`, DELETE `/{id}`. Все операции требуют Bearer JWT.
Gateway заменяет `X-User-Id` значением `sub`; чтение и удаление разрешены владельцу.

Лимит файла — 20 MiB; MIME allowlist: PNG, JPEG, PDF, text/plain, MP3, MP4. Проверяется
заявленный MIME, а не содержимое документа. Имя нормализуется, пути и управляющие
символы удаляются. SHA-256 вычисляется при передаче в MinIO. Servlet сохраняет
multipart на диск; MinIO SDK использует ограниченные части по 5 MiB. Скачивание
передаёт InputStream с attachment и nosniff, без загрузки всего файла в heap.

Загрузка сначала фиксирует PENDING, затем сохраняет объект и одной транзакцией
переводит метаданные в READY с FileStored в Outbox. При ошибке удаляется объект;
незавершённая очистка остаётся в БД для повторной попытки. Потеря подтверждения
успешного commit не приводит к удалению READY объекта. Повторный POST создаёт
новый файл; клиенту не обещается идемпотентность загрузки.

Удаление переводит READY в DELETING, удаляет объект и одной транзакцией фиксирует
DELETED с FileDeleted. Повторный DELETE владельца возвращает 204 без нового
события. Раз в минуту recovery обрабатывает до 50 PENDING/DELETING старше 10 минут.
Незавершённая загрузка не порождает FileDeleted. Tombstone сохраняется для повторов.
Недоступность хранилища возвращает 503; объекты в процессе изменения — 409.

Compose собирает MinIO из исходного закреплённого релиза
RELEASE.2025-10-15T17-29-55Z: готовые публичные образы больше недоступны.
Первая сборка требует сети для Go dependencies. Настройки: MINIO_ENDPOINT,
MINIO_ACCESS_KEY, MINIO_SECRET_KEY, MINIO_BUCKET, FILE_DB_USER, FILE_DB_PASSWORD.
Локальные значения Compose предназначены для разработки. Порты MinIO и БД
не публикуются; данные находятся в отдельных volumes.

Проверка: `./gradlew :services:erudit-file:test :services:erudit-file:build`.
Testcontainers собирает тот же MinIO Dockerfile и запускает настоящие PostgreSQL,
MinIO и Kafka. HTTP-сценарий проходит через отдельный Gateway с подписанным JWT,
проверяет владельца, ограничения, скачивание, повторы удаления и события Kafka.

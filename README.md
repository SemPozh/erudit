# ERUDIT — ЛР4

ЛР2 и ЛР3 завершены и сданы. Текущая работа — ЛР4: Kafka, файловый сервис,
событийные уведомления и Clean Architecture. [Карта миграции и правила событий](docs/events/architecture.md),
[события quiz/payment и асинхронный AI](docs/events/quiz-payment-ai.md),
[открытые задачи](tasks/todo/). Kafka и [файловое хранилище MinIO](docs/file-service.md)
входят в окружение Compose.

Девять бизнес-сервисов, Gateway, Config Server, Eureka, девять PostgreSQL,
ClickHouse, три брокера Kafka и MinIO.
Root Gradle — агрегатор и архитектурные/contract tests, без приложения, datasource
и монолитного Docker image. Модули перечислены в `settings.gradle.kts`.

```powershell
./gradlew test openApiValidate build
./scripts/reset-demo.ps1
./scripts/smoke-demo-contracts.ps1
./scripts/smoke-e2e.ps1
./scripts/smoke-resilience.ps1
./scripts/smoke-lab4.ps1
```

Java 25, Docker Compose v2 и PowerShell 7.5+. Обычное окружение:
`docker compose up --build -d --wait`, Gateway/Swagger на порту 8089.
Для метаданных локальных образов используйте `scripts/build-images.ps1`:
он фиксирует Git SHA, UTC, dirty-state и проверяет UID 10001 всех 12 приложений.
После сборки: `docker compose up -d --no-build --wait`.

Demo — отдельный проект erudit-demo на порту 18089; reset разрешён только этому
семейству имён и не удаляет данные обычного проекта. Swagger:
http://localhost:18089/swagger-ui/index.html. Секреты окружения задаются через
локальный `.env` (не коммитить), пример — `.env.example`.

- [Demo fixtures и stateful сценарии](docs/demo-runbook.md)
- [Архитектура и владельцы](docs/lab2-architecture.md)
- [Gateway E2E, resilience и CI gate](docs/system-gates.md)
- [Удаление legacy, соответствие маршрутов и история](docs/legacy-retirement.md)
- [Изоляция баз и baseline](docs/database-isolation.md)
- [Gateway Swagger](docs/gateway-swagger.md)
- [Миграция медиа на fileId](docs/content-file-migration.md)
- [Финальная приёмка ЛР4](docs/lab4-acceptance.md)
- [ADR Clean Architecture ЛР4](docs/adr/001-clean-architecture-lab4.md)

В ветке ЛР3 внешние API защищены Spring Security и JWT в заголовке `Authorization: Bearer <token>`.
Роль и `X-User-Id` формирует Gateway из проверенного токена; пользовательские значения этих заголовков игнорируются.
Получить demo-токен можно через `POST /api/v1/auth/login` с `demo@erudit.local` / `password`.
AI/payment/notificator работают локально, email/push/SMS не отправляются.
Сервисные OpenAPI в `services/erudit-*/src/main/resources/static/openapi.yaml` —
источник внешнего контракта. `docs/api/public-operations.json` фиксирует утверждённые
91 method/path/operationId. Изменение списка требует явного обновления baseline.

История ЛР1 сохранена в Git и `docs/history/legacy-inventory.json`;
старые aliases уже не входили в сервисные контракты после №93. Исторические
документы ЛР1 не являются инструкцией запуска текущей системы.

Финальная матрица требований, каталог API и демонстрация: [приёмка ЛР2](docs/lab2-acceptance.md).

## Clean Architecture (task 109)

User, quiz and admin use `domain`, `application` (use cases and ports),
`adapter.in.web`, `adapter.out.persistence/http/security`, and `config` packages.
Domain and application have no Spring, JDBC, Feign or generated OpenAPI dependencies.
Web adapters implement the generated API interfaces and map HTTP DTOs to application inputs/results.
Output adapters implement application ports; only configuration wires implementations together.

User and quiz configuration applies transactions around use cases: registration creates
the user and settings atomically; assessment submission commits its result and learning
program together. Admin audit intent and outcome retain separate `REQUIRES_NEW`
transactions so downstream failures cannot roll back the audit trail.
`CleanArchitectureTest` in each module checks dependency direction and package cycles;
use-case tests instantiate plain Java services with mocked ports.

Kafka adapters and event-publisher wiring depend on tasks 100/102 and the producer tasks
105/106. Existing synchronous integrations remain behind output ports until those contracts land.

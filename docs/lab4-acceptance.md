# Приёмка лабораторной работы №4

Запуск: `./scripts/smoke-lab4.ps1`.

Скрипт создаёт чистый disposable Compose-проект, ждёт health/Eureka/Config Server, проверяет Swagger Gateway, авторизацию, content/quiz/payment, файлы и уведомления. Затем валидирует Kafka topics, останавливает один из трёх brokers, убеждается, что реплицированный topic доступен, возвращает broker и проверяет recovery.

| Требование | Проверка | Результат |
| --- | --- | --- |
| Kafka, 3 brokers | topic smoke + broker stop | RF=3, min ISR=2 |
| Файлы | demo contracts | upload/download/delete, ownership |
| Уведомления | E2E | domain event, list/read, retry/DLT |
| Security | authenticated E2E | 401/403, spoofed headers удалены |
| Изоляция | `docker compose port` | наружу опубликован только Gateway |
| Clean Architecture | Python guard + ArchUnit | dependency rule соблюдён |
| Качество | module `check` | Testcontainers и coverage ≥80% |

Результат: `build/lab4-acceptance.json`. Диагностика: `docker compose ps`, `docker compose logs <service>`. Сброс: `docker compose -p erudit-demo-lab4 down -v --remove-orphans`.

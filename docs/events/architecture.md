# Событийная архитектура ЛР4

ЛР2 и ЛР3 завершены и сданы. Этот документ задаёт целевую архитектуру ЛР4,
а не утверждает, что Kafka или файловый сервис уже реализованы.
Источник машинной проверки — [topology.json](topology.json).
Задача №100 ЛР4 отличается от исторической №100 ЛР2 в `tasks/done/lab2/100.md`.

## Границы и взаимодействия

```mermaid
flowchart LR
    HTTP[Клиент] --> Gateway[Gateway: JWT и роли]
    Gateway --> Services[HTTP adapters сервисов]
    Services --> UC[Application use cases]
    UC --> DB[(Своя БД + Outbox)]
    DB --> Publisher[Outbox publisher]
    Publisher --> Kafka[Kafka: 3 brokers, RF 3, min ISR 2]
    Kafka --> Inbox[Consumer adapter + Inbox]
    Inbox --> Consumer[Application use case потребителя]
    Consumer --> OwnDB[(Своя БД)]
    Kafka --> Retry[Retry с ограничением попыток]
    Retry --> DLT[DLT: диагностика и audited replay]
    File[erudit-file] --> MinIO[(MinIO)]
    File --> DB
```

Gateway остаётся единственной внешней точкой HTTP и формирует доверенный
`X-User-Id` из JWT. Внутренний actor ID передаётся только из проверенного контекста.
Domain/application работают с портами, транспорт и сериализация живут в adapters.
Базы данных принадлежат сервисам; shared SDK содержит envelope и технические
механизмы, без общих Entity и бизнес DTO.

| Producer | Consumer | События / назначение | Задача |
|---|---|---|---|
| user | notificator | UserCreated, UserBlocked, UserDeleted | 105, 107 |
| content | notificator | ContentCreated, ContentPublished, ContentArchived, ContentModerationRequested | 105, 107 |
| quiz | notificator | QuizCompleted, AssessmentCompleted, CompetitionFinished, CompetitionInvited | 106, 107 |
| payment | notificator | PaymentSucceeded, PaymentFailed, SubscriptionChanged | 106, 107 |
| quiz | ai-platform | QuizGenerationRequested | 106 |
| ai-platform | quiz | QuizGenerationCompleted/Failed | 106 |
| file | content | FileStored, FileDeleted | 103, 104 |
| admin | notificator | NotificationRequested: административная отправка | 107 |
| notificator | notificator | NotificationDeliveryRequested | 108 |
| notificator | event-receiver | NotificationSent/Failed: аналитика доставки | 108 |

Последние четыре сценария сохраняют существующие приглашения, admin enqueue и
аналитику, а не теряют их при удалении синхронных клиентов. В задаче 106 добавить
CompetitionInvited к quiz events; в 107 реализовать admin Outbox и ответ 202 вместо
синхронного notification ID. Это явное изменение admin HTTP-контракта должно
попасть в OpenAPI и тесты соответствующего PR. События не включают текст сообщений:
передаются IDs, template code и минимальные параметры.

## Решения для текущих HTTP-контрактов

Все 18 операций инвентаризированы в `httpOperations` каталога. Проверка сравнивает
method/path/context/target с исходниками и требует решения при любом изменении.

| Feign context | Операции | Решение и причина |
|---|---|---|
| adminUser | GET users, GET user state, POST block | Sync: поиск и подтверждённый результат блокировки для аудита; UserBlocked публикует user |
| adminContent | GET moderation queue, POST moderation, GET reports, POST resolve | Sync: HTTP требует итог модерации/разбора жалобы; domain facts публикует content |
| adminNotification | GET template | Sync: проверка шаблона до принятия команды |
| adminNotification | POST enqueue | Async: NotificationRequested из admin Outbox, HTTP 202 в задаче 107 |
| adminPayment | GET subscription, GET payments | Sync: актуальный ответ пользователю |
| internalUserClient | GET user | Sync: quiz проверяет активность участника, payment — владельца подписки |
| internalEntitlementClient | GET entitlement | Sync: content проверяет premium-доступ до отдачи контента |
| internalAiClient | POST quiz-generations | Async: quiz generation request/result, 202 + operation ID и status query в 106 |
| internalAiClient | POST content-cards | Sync: короткая генерация карточки с ограниченным timeout, circuit breaker и локальным fallback |
| internalNotificationClient | POST notification | Async: CompetitionInvited вместо best-effort enqueue |
| internalContentClient | GET content | Не используется включёнными callers; контракт нельзя активировать без пересмотра каталога |
| internalModerationClient | POST moderation | Не используется; активный admin moderation описан отдельно |

Feign registration и существующие client imports зафиксированы отдельно. Новые
импорты требуют пересмотра границ и каталога. Единственный legacy direct URL —
notificator AnalyticsClient; задача 108 удаляет его в пользу notifications.events.
Добавление других прямых HTTP URL в production Java сервисов блокируется.
Это статическая проверка исходников, а не сетевой firewall: динамические URL и
внешние provider integrations требуют отдельного ревью и integration tests.

## Задания и доменные факты

* SubscriptionMaintenance сохраняется: expiry и SubscriptionChanged записываются
  одной транзакцией в задаче 106; повторный запуск не повторяет переход состояния.
* NotificationScheduler заменяется Kafka delivery consumer в 108. Результат отправки
  и исходящее событие доставки фиксируются согласованно; нынешний best-effort
  HTTP publish с подавлением ошибок удаляется.
* Новые Outbox polling jobs вводятся в 102 и добавляются в jobs каталога.
  Периодическое извлечение событий ограничивается batch size и блокировкой строк.

## Envelope, совместимость и доставка

Обязательные поля: `eventId` (UUID), `eventType` (без суффикса версии),
`eventVersion` (положительное целое), `occurredAt` (UTC ISO-8601), `producer`
(service ID), `correlationId`, nullable `actorId`, объект `payload`. Каталог
использует компактное имя схемы `UserCreatedV1` = eventType UserCreated/version 1.
Kafka key — aggregateId из payload; для генерации это operation ID, для доставки —
notification ID. Producer не может подставлять произвольный actor от HTTP клиента.

Совместимое расширение добавляет необязательные поля; consumer игнорирует
неизвестные поля. Удаление, переименование и изменение типа требуют новой версии
схемы и периода параллельного чтения. Неизвестная версия направляется в DLT,
а не останавливает partition. Контракты payload принадлежат producer-сервису.

Гарантия — at-least-once. Бизнес-данные и Outbox пишутся одной транзакцией.
Publisher с `acks=all` и idempotence отмечает запись опубликованной после ack;
сбой между ack и отметкой допускает повтор. Inbox с уникальным eventId и
бизнес-эффект пишутся одной транзакцией. Kafka offset подтверждается после commit.
Ручной replay сохраняет исходный eventId и отдельно аудирует попытку.
Внешняя отправка использует стабильный idempotency key notificationId, если
провайдер его поддерживает. При неизвестном результате timeout требуется
reconciliation; exactly-once внешней отправки без поддержки провайдера не обещается.

Базовые топики имеют минимум 3 partitions, RF=3, min ISR=2 и retention 168 часов.
Retry принадлежит обрабатывающему consumer, DLT хранится 336 часов. Retry policy
задачи 102/108: максимум 5 попыток, exponential backoff 1/5/30/120/600 секунд,
затем DLT; validation/version errors сразу DLT. Ошибка одной записи не должна
запускать бесконечный tight loop. Retry может нарушить порядок бизнес-эффектов:
consumer проверяет aggregate version и откладывает события с пропусками.

Пароли, hashes, JWT, email, содержимое файлов и тексты уведомлений в события не
включаются. Логи содержат IDs, type/version и код ошибки, без payload.
Retention ограничивает срок хранения IDs; доступ к Kafka и MinIO внутренний.

## Файлы

Metadata принадлежит erudit-file, bytes — MinIO; content хранит только fileId.
Content синхронно проверяет ownership/MIME через порт erudit-file перед привязкой.
FileDeleted асинхронно очищает ссылку идемпотентно; отсутствие object после
удаления немедленно даёт 404, даже пока consumer не обновил content.
Загрузка/удаление object и SQL не образуют общей транзакции: задача 103 реализует
состояния metadata и reconciliation для частичных сбоев, Outbox публикует
FileStored/FileDeleted только после подтверждённого перехода состояния.

## Поэтапная миграция и проверка

1. №100: согласовать каталог и guards; текущие HTTP потоки продолжают работать.
2. №101: поднять три брокера, идемпотентный topic init из каталога, проверить ISR.
3. №102: внедрить SDK/Outbox/Inbox, contract fixtures и тесты rollback/duplicate.
4. №103–106: включать producers по одному; consumers сначала в shadow mode без
   бизнес-эффекта. Сравнить IDs и наблюдаемую последовательность с HTTP baseline.
5. №107–108: для каждого flow переключать единственный источник эффекта на Kafka
   флагом конфигурации. Не отправлять уведомление одновременно по HTTP и Kafka.
   Дождаться обработки старых очередей до удаления HTTP producer.
6. №110–111: завершить порты и adapters, обновить guards при каждом переносе.
7. №112: outage/recovery, broker failure, duplicate/restart/replay и Gateway E2E.

Откат переключения допустим до удаления старого пути; Inbox/eventId сохраняются.
После удаления HTTP путь возвращается только отдельным совместимым изменением.
Перед сокращением retention проверить consumer lag и отставшие Outbox записи.

Локальная проверка: `python scripts/event_topology.py`,
`python scripts/test_event_topology.py` или Gradle `verifyEventTopology testEventTopology`.
Gradle `test/check` и CI plan запускают guard автоматически. Python 3.10+ без
сторонних библиотек; переменная `PYTHON` задаёт исполняемый файл для Gradle.
Проверки ловят рассогласование каталога, слабую репликацию, неверных участников,
потерянные retry/DLT schemas, новые Feign операции, client imports, jobs и прямые URL.

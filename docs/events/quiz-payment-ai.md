# Quiz, payment и AI после задачи 106

QuizCompleted и AssessmentCompleted фиксируются после успешного перехода STARTED
в COMPLETED. Повторный submit не порождает событие. Завершение соревнования:
POST `/api/v1/competitions/{id}/finish`, только владелец, повтор даёт 204 без нового
CompetitionFinished. CompetitionInvited заменяет синхронный вызов notificator;
повторная вставка приглашения также не публикуется.

PaymentSucceeded/PaymentFailed и SubscriptionChanged сохраняются в Outbox в той же
транзакции, что и изменение БД. Webhook claim, проверка времени события, изменение
подписки, payment и Outbox откатываются вместе. Дубликат provider/event ID не
повторяет эффект; прежняя проверка fingerprint продолжает запрещать подмену тела.
События платежей имеют key=userId; quiz completion — attempt/session ID,
соревнования — competition ID. Payload не содержит receipt или секрет подписи.

Вызов генерации из QuizService заменён асинхронной операцией:

1. Автор отправляет POST `/api/v1/ai/quiz-generations` с seed и sourceText.
2. Quiz сохраняет PENDING и QuizGenerationRequested в своей транзакции и отвечает
   202 с operation ID и Location. Gateway разрешает AUTHOR/SUPERVISOR.
3. AI worker принимает ai.quiz.requested, использует собственные PostgreSQL Inbox
   и Outbox, вызывает provider и публикует QuizGenerationCompleted/Failed.
4. Quiz consumer обновляет операцию через Inbox. GET по Location доступен владельцу
   и возвращает PENDING, COMPLETED с result либо FAILED с errorCode.
5. Результат можно явно использовать при обычном создании викторины. POST quizzes
   сохраняет переданные автором варианты и не ждёт удалённой генерации.

Маршруты `/api/v1/ai/quiz-generations` принадлежат Quiz как владельцу операции;
Gateway направляет их в erudit-quiz. AI не читает quiz DB: у worker отдельная
`erudit_ai`, private network ai-db и переменные AI_DB_USER/AI_DB_PASSWORD.
Прежний внутренний Feign-контракт генерации остаётся неактивным для совместимости;
синхронная query генерации короткой content-card не меняется.

AI worker переносит временные ошибки в ai-platform.retry (три повторения с короткой
задержкой), затем в ai-platform.dlt. Headers: x-retry-attempt, x-original-topic,
x-error-class, x-correlation-id. После исчерпания попыток валидная операция получает
Failed через Outbox. Невалидный envelope попадает в DLT без создания результата.
Ошибка отправки retry/DLT не подтверждает исходное сообщение. Ошибки результата
quiz повторяются три раза в текущей partition, затем переходят в quiz.dlt со
стандартными exception headers Spring Kafka. Повторы DLT допустимы при потере ack.

Correlation ID берётся из HTTP requestId/MDC или Kafka envelope и переносится в
результат. Inbox и бизнес-эффект коммитятся вместе. Провайдер может быть вызван
повторно после rollback; ровно один результат фиксируется для event ID.

Outbox получил sequence и проверку неопубликованного предшественника для той же
пары topic/key. Ошибка раннего события блокирует последующие события aggregate,
но не другие aggregate. За один sweep отправляется не более одного события пары;
новый sweep берёт следующее после commit. Выполните новые Flyway migrations всех
затронутых владельцев вместе с обновлением общего SDK.

Локальные тесты используют настоящий Kafka и отдельные PostgreSQL Quiz/AI;
проверяют 202 до выполнения provider, результат, дубликат, correlation, retry/DLT,
откат принятия операции и атомарность webhook. Отдельный Testcontainers-тест
приостанавливает Kafka container, проверяет ограниченную ошибку отправки и recovery.

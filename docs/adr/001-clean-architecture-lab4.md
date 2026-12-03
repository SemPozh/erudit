# ADR 001: единое правило зависимостей ЛР4

Статус: принято, 3 декабря 2026 года.

Каждый бизнес-сервис разделяется на `domain`, `application` и `adapter`. Domain содержит инварианты и значения, application — use cases и порты. Web/Kafka — входные adapters, JDBC/R2DBC/ClickHouse/MinIO/Feign/provider — выходные. Зависимости направлены внутрь; application не импортирует Spring, транспорт, generated OpenAPI или persistence SDK.

Gateway остаётся инфраструктурным boundary: JWT/security, routing, contract catalog и observability не являются доменной логикой. Config Server и Eureka не получают фиктивных domain-слоёв. Реактивный event-receiver изолирует ClickHouse JDBC на bounded-elastic scheduler.

Исторические `controller/service/repository/model` фасады являются adapters совместимости. Новые use cases создаются в application; `scripts/verify-clean-architecture.py` и модульные `CleanArchitectureTest` запрещают обратные зависимости. Исключения для generated OpenAPI ограничены web adapters.

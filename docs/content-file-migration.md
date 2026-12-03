# Медиа контента после задачи 104

ContentRequest принимает nullable `fileId` вместо `mediaUrl`. Автор сначала
загружает файл через `/api/v1/files`, затем передаёт ID при создании/изменении
контента. Ответ содержит `fileId` и вычисляемый `downloadUrl`. Права скачивания
остаются такими же, как у erudit-file: ссылка требует JWT владельца файла.
Привязка не делает приватный файл общедоступным и не обходит premium gate.

Feign query проверяет владельца, готовность и MIME до commit. Для ARTICLE,
FACT_CARD, COMBINED и QUIZ_BLOCK разрешены PNG/JPEG/PDF/text, для AUDIO — MP3,
для VIDEO — MP4. File-service также принимает MP3/MP4 с прежним лимитом 20 MiB.
Недоступный сервис даёт 503, неподходящий/удалённый файл — 400, чужой — 403.
Событие FileDeleted V1 очищает все ссылки на файл, не меняя статус контента.
Inbox и tombstone в той же транзакции защищают от повторов и гонки attach/delete.
Ошибки consumer повторяются три раза, затем исходная запись уходит в content.dlt.

Локальные POST/GET `/api/v1/media` отвечают 410. Content больше не читает и не
пишет локальные файлы. Миграция V5 сохраняет старые URL, имена и storage keys
в `legacy_content_media`, затем заменяет колонку на nullable `file_id`.
Объекты нельзя автоматически приписать автору: прежняя схема не хранила владельца.
Ссылки на внешние URL также сохраняются для ручной сверки, без скачивания извне.

Старый `content_media_data` остаётся объявленным volume без подключения к сервису.
Его нельзя удалять до завершения сверки и резервного копирования. Сделайте копию
volume в отдельный каталог, подключив исходник read-only; не запускайте `down -v`
для рабочего проекта. Из `legacy_content_media` подготовьте явный manifest:

```json
[{"contentId":"11000000-0000-0000-0000-000000000001","storageKey":"old-key",
  "name":"old.png","contentType":"image/png",
  "draft":{"categoryId":"10000000-0000-0000-0000-000000000001","type":"ARTICLE",
    "title":"Old content","description":"Description","body":"Source text",
    "difficulty":"BEGINNER","estimatedMinutes":1,"premiumLocked":false,"tags":[]}}]
```

В manifest должны быть проверенные актуальные поля контента и файлы одного автора.
Перед запуском остановите редактирование затронутого контента, чтобы не перезаписать
изменения старым draft. JWT автора передайте в `MIGRATION_AUTHOR_JWT`, не в manifest.

```powershell
python scripts/migrate-content-media.py --manifest build/media.json --root build/legacy-media --journal build/media-journal.json --dry-run
python scripts/migrate-content-media.py --manifest build/media.json --root build/legacy-media --journal build/media-journal.json --gateway http://localhost:8089
```

Скрипт передаёт файл частями, сохраняет ID до PUT и возобновляет неуспешную привязку
без повторной загрузки. Потеря ответа POST до записи journal требует ручной сверки
созданного объекта: сервер не обещает идемпотентность POST. PUT возвращает контент
на модерацию. Скрипт не удаляет исходники и не меняет чужую БД. Сверьте каждый
fileId и скачанные байты, запишите результат в migrated_file_id архивной таблицы
через администратора content DB. Только после сверки и отдельного решения удалите
старый volume. Demo fixtures не содержат фиктивных fileId.

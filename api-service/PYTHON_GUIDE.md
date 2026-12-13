# Python в You Can Book · ЛР2, ЛР3 и ЛР4

Открой проект в PyCharm. Все ссылки ниже ведут к файлам внутри `api-service`. Для быстрой демонстрации достаточно пройти по трём строкам таблицы.

| Вопрос | С чего начать | Куда перейти |
|---|---|---|
| Как клиент бронирует мероприятие? | [bookings.py](app/api/routers/bookings.py) → `book` | [booking_service.py](app/services/booking_service.py) → `book` → [base.py](app/repositories/base.py) → `create` |
| Откуда берутся баллы в выдаче? | [recommendations.py](app/api/routers/recommendations.py) → `get_recommendations` | [recommendation_service.py](app/services/recommendation_service.py) → `GetRecommendations` |
| Кто получает уведомление? | [booking_service.py](app/services/booking_service.py) → `BOOKING_CREATED` | [outbox.py](app/services/outbox.py) → `enqueue` → [outbox_worker.py](app/outbox_worker.py) → `publish` |

## ЛР2. От HTTP-запроса до записи в БД

В Postman клиент отправляет `POST /api/bookings`, заголовок `Authorization: Bearer <JWT>` и JSON `{"event_id":13}`. Здесь 13 — условный ID будущего мероприятия.

1. [main.py](app/main.py) создаёт FastAPI и добавляет общий префикс `/api`. В [роутере броней](app/api/routers/bookings.py) префикс `/bookings` и декоратор `@router.post("")` образуют оставшуюся часть маршрута. Там же указан код успеха 201.
2. [schemas/bookings.py](app/schemas/bookings.py) описывает вход и выход. `BookingCreate` проверяет ID и комментарий. `BookingOut` задаёт поля, которые увидит клиент в JSON.
3. [api/deps.py](app/api/deps.py) объясняет, откуда берутся параметры обработчика. `CurrentUser` означает «проверь токен и загрузи пользователя». `Bookings` означает «создай BookingService с сессией БД». В записи `Annotated[BookingService, Depends(get_booking_service)]` первое значение — тип, второе — инструкция FastAPI, какую функцию вызвать.
4. [booking_service.py](app/services/booking_service.py) проверяет дату, статус мероприятия и наличие активной брони. Метод `book` сохраняет бронь и событие уведомления одной транзакцией. При одновременных запросах уникальный индекс защищает от второй активной брони.
5. [repositories/booking.py](app/repositories/booking.py) содержит поиск активных броней. Метод `create` унаследован от [BaseRepository](app/repositories/base.py). `flush()` отправляет INSERT в БД и позволяет получить ID. `commit()` в сервисе фиксирует все изменения транзакции.
6. [models/booking.py](app/models/booking.py) описывает таблицу и связи. Полученный объект SQLAlchemy FastAPI преобразует в ответ по схеме `BookingOut`.

**Как объяснить вход.** [auth.py](app/api/routers/auth.py) принимает `username` и `password` как форму. [user_service.py](app/services/user_service.py) находит пользователя и проверяет пароль. [security.py](app/security.py) работает с bcrypt и JWT. В JWT поле `sub` содержит ID пользователя, `exp` — срок действия. При следующем запросе сервер читает актуальную роль из БД. В [permissions.py](app/services/permissions.py) видно, кто вправе управлять мероприятием. Свою бронь также видит владелец.

## ЛР3. Рекомендации по gRPC

Покажи `GET /api/recommendations?limit=3` с токеном клиента. Раскрой поля `event` и `score`.

1. [Роутер](app/api/routers/recommendations.py) принимает пользователя, готовый сервис и лимит от 1 до 50. По умолчанию возвращается до 10 карточек. При ошибке RPC обработчик отвечает 503.
2. [BookingRepository.visits_by_category](app/repositories/booking.py) выбирает только брони текущего пользователя со статусом `ATTENDED`. JOIN связывает бронь с категориями, GROUP BY группирует строки по категории, COUNT считает посещения.
3. [RecommendationService](app/services/recommendation_service.py) передаёт Java только статистику и лимит. В `main.py` один канал gRPC открывается на время работы процесса. `stub` — Python-объект с методом удалённого вызова. `await` позволяет обрабатывать другие запросы во время ожидания.
4. Java сама запрашивает каталог через `GET /api/events`. Каталог читает БД напрямую через сервис и репозиторий. Java возвращает упорядоченные пары ID и балла.
5. [EventRepository.get_available_many](app/repositories/event.py) загружает доступные будущие события по ID. Python складывает их в словарь и проходит по ответу Java. Если Java вернула 42, 99, 16, а в БД остались 16 и 42, клиент получит 42, 16. Так сохраняется порядок с пропуском недоступной карточки.

**Пример расчёта.** Клиент посетил концерт с категориями «Музыка» и «Джаз», затем ещё один концерт только с категорией «Музыка». Python отправит два счётчика — 2 и 1. Java даст новому мероприятию с обеими категориями 3 балла. При пустой истории Java использует время начала и ID для сортировки равных баллов.

## ЛР4. От брони до Kafka

1. В [booking_service.py](app/services/booking_service.py) найди `enqueue`. При создании брони получатель — `event.organizer_id`. Если организатор отсутствует, список получателей пуст и запись пропускается.
2. [services/outbox.py](app/services/outbox.py) формирует JSON с уникальным `messageId`, типом, временем, ID мероприятия, получателями и деталями. [models/outbox.py](app/models/outbox.py) описывает таблицу. Сервис фиксирует бронь и запись outbox вместе.
3. [outbox_worker.py](app/outbox_worker.py) работает отдельным процессом. `run` подключается к Kafka, `process_pending` запускает цикл, `claim` временно закрепляет за воркером одну запись. Транзакция заканчивается до сетевого запроса.
4. `publish` отправляет JSON в `notification-events` с ключом ID мероприятия. `finish` после подтверждения записывает `sent_at`. При сбое увеличивается счётчик попыток и назначается следующая отправка с задержкой до пяти минут.
5. Java читает сообщение из Kafka и отправляет его активным WebSocket-сессиям адресата. В логах Python подтверждение Kafka означает приём сообщения брокером. Доставку организатору видно в его WebSocket.

**Что сказать на защите.** Python-воркер выступает producer, Kafka — брокером, Java — consumer. При сбое после подтверждения Kafka и до записи `sent_at` возможна повторная отправка с тем же `messageId`. Такой способ доставки называют «как минимум один раз».

## Где искать остальные файлы

| Группа | Файлы и назначение |
|---|---|
| Настройки и подключение | [config.py](app/config.py) читает переменные окружения. [db.py](app/db.py) управляет подключениями и выдаёт сессию на запрос. Для gRPC с хоста используется `localhost:50051`, внутри Compose — `recommendation:50051`. |
| Каталог | В [routers](app/api/routers) файлы `events.py`, `categories.py`, `locations.py` работают с [catalog_service.py](app/services/catalog_service.py). Там же находятся перенос и отмена мероприятия. |
| Друзья, приглашения, отзывы | `friends.py` и `invitations.py` вызывают [friend_service.py](app/services/friend_service.py). Принятие приглашения тоже создаёт бронь. `feedback.py` вызывает [feedback_service.py](app/services/feedback_service.py). |
| Типы и ошибки | [enums.py](app/models/enums.py) задаёт допустимые роли и статусы. [exceptions.py](app/services/exceptions.py) описывает ошибки сервисов. В `main.py` они преобразуются в HTTP-ответы. |
| Контракт gRPC | [generate_grpc.py](scripts/generate_grpc.py) генерирует клиент по общей [схеме](../recommendation-service/src/main/proto/recommendations.proto). В `app/grpc_client` файл `recommendations_pb2.py` описывает сообщения, `recommendations_pb2_grpc.py` — методы RPC. `buf/validate/validate_pb2.py` содержит определения правил валидации. |
| База и проверки | [alembic/versions](alembic/versions) — история структуры БД. `scripts/seed.py` очищает и заполняет учебные таблицы. `scripts/demo.py` показывает сценарии. [test_recommendations.py](tests/test_recommendations.py) проверяет HTTP с подменой gRPC, [test_outbox.py](scripts/test_outbox.py) — события в PostgreSQL и повтор отправки при имитации сбоя. |

**Поиск в PyCharm.** Ctrl+Shift+F ищет фрагмент URL или тип события по проекту. Ctrl+B на имени метода открывает определение. Alt+F7 показывает места вызова.

**Источники.** Код ветки `grpc-check`. Лекция 6 «Контейнеризация и Docker», слайды 27 и 34–37 о сети и конфигурации. Лекция 7 «Микросервисы. Kubernetes», слайды 19–20 о взаимодействии через RPC и события.

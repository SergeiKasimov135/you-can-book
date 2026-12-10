# Уведомления в You Can Book

**Event-driven архитектура** — компоненты реагируют на уже произошедшие события. При бронировании API одной транзакцией сохраняет бронь и событие BOOKING_CREATED в notification_outbox. Клиент получает ответ, не дожидаясь Kafka. При откате обе записи исчезают.

**Producer–consumer** — один компонент публикует сообщения, другой читает и обрабатывает их. У нас producer — Python-процесс outbox-worker. Он отправляет JSON в топик Kafka notification-events с ключом eventId. Consumer — Java-сервис notification. Он доставляет уведомление по WebSocket подключённым получателям. Для брони это организатор, для переноса — посетители с активной бронью.

Worker отмечает sent_at после подтверждения Kafka. При сбое он повторяет отправку с прежним messageId. Возможны дубли. Гарантия «как минимум один раз» относится к публикации в Kafka. Истории для офлайн-пользователей нет.

## Демонстрация

1. Из корня выполнить `docker compose up -d --build postgres api nginx kafka notification outbox-worker`. У API и worker общий образ и разные команды запуска.
2. В Postman получить JWT организатора и клиента через POST /api/auth/login (x-www-form-urlencoded, username и password).
3. Открыть ws://localhost:8081/ws/notifications и отправить `{"type":"AUTH","token":"JWT_ОРГАНИЗАТОРА"}`. Дождаться AUTH_OK.
4. От клиента отправить POST http://localhost:8080/api/bookings с Bearer-токеном и JSON `{"event_id":12}`. Подставить ID будущего мероприятия этого организатора. Показать BOOKING_CREATED в WebSocket.
5. Сравнить messageId с выводом `docker compose logs --tail 20 outbox-worker`.

Код — [бронь](app/services/booking_service.py), [формирование JSON](app/services/outbox.py), [публикация](app/outbox_worker.py), [контракт Java](../notification-service/README.md).

Источники — лекция 7 «Микросервисы. Kubernetes», слайды 19–20 (события и асинхронное взаимодействие), лекция 6 «Контейнеризация и Docker», слайды 27, 34–37 (DNS и Compose), PYTHON_OUTBOX_PLAN.md, разделы 2–6 (контракт и гарантии).

# Recommendation Service

FastAPI получает ID пользователя из токена и вызывает
`recommendations.v1.RecommendationService/GetRecommendations` с полями `user_id` и `limit`.
Java 21 / Spring Boot читает два представления PostgreSQL через JDBC.

| Представление | Данные |
| --- | --- |
| `public.recommendation_user_stats` | Число посещений со статусом `ATTENDED` по категориям для запрошенного пользователя |
| `public.recommendation_candidates` | ID, дата начала и массив ID категорий будущих событий со статусом `SCHEDULED`. Для события без категорий массив пуст |

Балл события равен сумме посещений по его уникальным категориям. Сначала идут
события с большим баллом, при равенстве — более ранние, затем с меньшим ID.
При пустой истории все баллы равны нулю. Java возвращает до `limit` пар
`event_id` и `score`. FastAPI подгружает карточки, сохраняя порядок и пропуская
уже недоступные события.

## Запуск

Compose передаёт обоим сервисам общие `POSTGRES_USER` и `POSTGRES_PASSWORD`.
Java использует режим чтения JDBC. На уровне PostgreSQL у неё те же права, что и у API.
При запуске API применяет миграцию Alembic `0006`, которая создаёт оба представления.

```bash
docker compose up -d --build api recommendation nginx
```

Обновляйте оба сервиса одновременно. Старый клиент передавал статистику
и несовместим с новым контрактом. Данные в существующем томе сохраняются.

### Локально без Compose

Задайте `DATABASE_URL` для API и экспортируйте `POSTGRES_USER` и `POSTGRES_PASSWORD`
для Java. В JDBC URL укажите фактические порт и имя базы.

```bash
cd api-service
python -m alembic upgrade head
cd ../recommendation-service
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5433/you_can_book_db ./gradlew bootRun
```

## Проверка

Клиент вызывает `GET /api/recommendations?limit=10` с Bearer-токеном.
Внутренний gRPC-доступ позволяет запросить рекомендации по произвольному
ID пользователя, поэтому порт 50051 в Compose опубликован только на localhost.

```bash
grpcurl -plaintext -d '{"userId":"7","limit":2}' localhost:50051 recommendations.v1.RecommendationService/GetRecommendations
```

Ошибки валидации запроса дают `INVALID_ARGUMENT`, ошибки чтения БД —
`UNAVAILABLE`, ошибки вычисления — `INTERNAL`. API преобразует ошибки gRPC в HTTP 503.

После изменения `src/main/proto/recommendations.proto` скопируйте изменения в
`api-service/app/grpc_client/recommendations.proto`, пересоберите Java
и обновите Python-клиент из его локальной схемы.

```bash
./gradlew test bootJar
cd ../api-service
python -m pip install -r requirements-test.txt
python -m scripts.generate_grpc
python -m unittest discover -s tests -v
```

Для проверки фильтров и статистики выполните от владельца тестовой базы
`psql -v ON_ERROR_STOP=1 -f tests/recommendation_views.sql` из каталога
`api-service` с настроенным подключением к PostgreSQL. Тест откатывает вставки.

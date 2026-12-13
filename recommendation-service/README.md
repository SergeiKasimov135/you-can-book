# Recommendation Service

Java 21 + Spring Boot 4.1 gRPC-сервис для рекомендаций городских мероприятий. Сервис получает статистику посещений по gRPC, запрашивает подходящие мероприятия у API Service по HTTP, преобразует их в `EventCandidate` и ранжирует. Контракт расположен в `src/main/proto/recommendations.proto`.

## Запуск

```bash
./gradlew bootRun
```

Сервер слушает порт `50051`. Для другого порта задайте переменную окружения `SPRING_GRPC_SERVER_PORT`.

Образ можно собрать и запустить отдельно:

```bash
docker build -t recommendation-service .
docker run --rm -p 50051:50051 recommendation-service
```

## Вызов

Метод `recommendations.v1.RecommendationService/GetRecommendations` принимает один запрос и возвращает один ответ. Для локальной проверки включена gRPC Reflection (`grpc-services`), поэтому `grpcurl` может прочитать контракт с сервера:

```bash
grpcurl -plaintext localhost:50051 list
```

Пример запроса (кандидаты загружаются самим сервисом из API Service):

```bash
grpcurl -plaintext -d '{"categoryStats":[{"categoryId":"7","visitCount":3},{"categoryId":"12","visitCount":1}],"limit":2}' localhost:50051 recommendations.v1.RecommendationService/GetRecommendations
```

Сервис выбирает события из доступного API-каталога. В JSON Protobuf поля `int64` представлены строками.

Некорректный запрос, например `{"limit":0}`, возвращает gRPC-статус `INVALID_ARGUMENT` с описанием нарушений. Недоступность каталога API возвращает `UNAVAILABLE`; внутренние ошибки вычисления или валидатора возвращают `INTERNAL`. Подробности остаются в журнале сервера.

## Правила ранжирования

Для каждого кандидата балл равен сумме числа посещений пользователя по его категориям. Повтор одной категории внутри кандидата учитывается один раз. Сортировка: балл по убыванию, затем ближайшая дата начала, затем ID мероприятия. Возвращаются первые `limit` результатов. При пустой истории все баллы равны нулю и порядок определяется датой и ID.

API Service должен собрать статистику по броням `ATTENDED` и передать её по gRPC вместе с `limit`. Список кандидатов в запросе отсутствует. Java-сервис читает будущие мероприятия со статусом `SCHEDULED` через `GET /api/events`, возвращает только ID и баллы; API Service получает карточки мероприятий из своей БД и сохраняет порядок результата.

Адрес API-каталога задаётся через `API_SERVICE_BASE_URL` (по умолчанию `http://api:8000`). В Compose адрес gRPC-сервиса — `recommendation:50051`; при локальном запуске Python API — `localhost:50051`.

Правила входных и выходных сообщений описаны в `.proto` через Protovalidate. При генерации Python-клиента из общего контракта нужно также предоставить импорт `buf/validate/validate.proto` и соответствующий сгенерированный Python-модуль. Сам gRPC-клиент не обязан запускать валидатор: запрос проверяется на сервере.

### Python-клиент

Эндпоинт `GET /api/recommendations?limit=10` принимает Bearer-токен.
Адрес gRPC задаётся через `RECOMMENDATION_GRPC_TARGET`.
По умолчанию для локального Python API это `localhost:50051`, а внутри Compose используется `recommendation:50051`.

Из папки `api-service` можно заново сгенерировать Python-клиент из Java-схемы и запустить тесты.

```powershell
python -m pip install -r requirements-test.txt
python -m scripts.generate_grpc
python -m unittest discover -s tests -v
```

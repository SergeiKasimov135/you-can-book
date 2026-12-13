import asyncio

from sqlalchemy.ext.asyncio import AsyncSession

from app.config import get_settings
from app.grpc_client.recommendations_pb2 import GetRecommendationsRequest
from app.grpc_client.recommendations_pb2_grpc import RecommendationServiceStub
from app.repositories import BookingRepository, EventRepository
from app.schemas.catalog import EventOut
from app.schemas.recommendations import RecommendationOut


class RecommendationService:
    def __init__(self, session: AsyncSession, stub: RecommendationServiceStub) -> None:
        self.bookings = BookingRepository(session)
        self.stub = stub
        self.events = EventRepository(session)

    async def get_recommendations(self, user_id: int, limit: int) -> list[RecommendationOut]:
        visits = await self.bookings.visits_by_category(user_id)
        request = GetRecommendationsRequest(limit=limit)
        for category_id, count in visits.items():
            request.category_stats.add(category_id=category_id, visit_count=count)

        # Java сама запрашивает каталог и возвращает ID в порядке рейтинга.
        timeout = get_settings().recommendation_grpc_timeout_seconds
        call = self.stub.GetRecommendations(request, timeout=timeout)
        try:
            response = await call
        except asyncio.CancelledError:
            call.cancel()
            raise

        ranked = response.recommendations
        if not ranked:
            return []

        event_ids = {item.event_id for item in ranked}
        events = await self.events.get_available_many(event_ids)
        by_id = {event.id: event for event in events}

        # SQL не гарантирует порядок ID. Обходим ответ Java и пропускаем исчезнувшие события.
        result = []
        for item in ranked:
            event = by_id.get(item.event_id)
            if event is None:
                continue
            card = EventOut.model_validate(event)
            result.append(RecommendationOut(event=card, score=item.score))
        return result

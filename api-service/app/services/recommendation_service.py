import asyncio

from sqlalchemy import func, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.config import get_settings
from app.grpc_client.recommendations_pb2 import GetRecommendationsRequest
from app.grpc_client.recommendations_pb2_grpc import RecommendationServiceStub
from app.models import Booking, BookingStatus, event_categories
from app.repositories.event import EventRepository
from app.schemas.catalog import EventOut
from app.schemas.recommendations import RecommendationOut


class RecommendationService:
    def __init__(self, session: AsyncSession, stub: RecommendationServiceStub) -> None:
        self.session = session
        self.stub = stub
        self.events = EventRepository(session)

    async def get_recommendations(self, user_id: int, limit: int) -> list[RecommendationOut]:
        stats = (
            select(event_categories.c.category_id, func.count().label("visit_count"))
            .select_from(Booking)
            .join(event_categories, event_categories.c.event_id == Booking.event_id)
            .where(Booking.user_id == user_id, Booking.status == BookingStatus.ATTENDED)
            .group_by(event_categories.c.category_id)
            .order_by(event_categories.c.category_id)
        )
        request = GetRecommendationsRequest(limit=limit)
        for category_id, count in await self.session.execute(stats):
            request.category_stats.add(category_id=category_id, visit_count=count)

        call = self.stub.GetRecommendations(
            request, timeout=get_settings().recommendation_grpc_timeout_seconds
        )
        try:
            response = await call
        except asyncio.CancelledError:
            call.cancel()
            raise

        if not response.recommendations:
            return []
        ids = {item.event_id for item in response.recommendations}
        by_id = {event.id: event for event in await self.events.get_available_many(ids)}
        return [
            RecommendationOut(event=EventOut.model_validate(event), score=item.score)
            for item in response.recommendations
            if (event := by_id.get(item.event_id)) is not None
        ]

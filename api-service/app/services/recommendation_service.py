from datetime import datetime, timezone

import grpc
from sqlalchemy import func, select
from sqlalchemy.ext.asyncio import AsyncSession
from sqlalchemy.orm import selectinload

from app.config import get_settings
from app.grpc_client.recommendations_pb2 import GetRecommendationsRequest
from app.grpc_client.recommendations_pb2_grpc import RecommendationServiceStub
from app.models import Booking, BookingStatus, Event, EventStatus, event_categories
from app.schemas.catalog import EventOut
from app.schemas.recommendations import RecommendationOut


class RecommendationService:
    def __init__(self, session: AsyncSession):
        self.session = session

    async def get_recommendations(self, user_id: int, limit: int) -> list[RecommendationOut]:
        settings = get_settings()
        candidates = select(Event).where(
            Event.status == EventStatus.SCHEDULED,
            Event.event_date >= datetime.now(timezone.utc),
            ~Event.bookings.any(
                (Booking.user_id == user_id) & (Booking.status == BookingStatus.BOOKED)
            ),
        ).options(
            selectinload(Event.location),
            selectinload(Event.categories),
            selectinload(Event.organizer),
        ).order_by(Event.event_date, Event.id).limit(settings.recommendation_candidate_limit)
        events = (await self.session.scalars(candidates)).all()
        if not events:
            return []

        stats = (
            select(event_categories.c.category_id, func.count(Booking.id))
            .select_from(Booking)
            .join(event_categories, event_categories.c.event_id == Booking.event_id)
            .where(Booking.user_id == user_id, Booking.status == BookingStatus.ATTENDED)
            .group_by(event_categories.c.category_id)
        )
        request = GetRecommendationsRequest(limit=limit)
        for category_id, count in await self.session.execute(stats):
            request.category_stats.add(category_id=category_id, visit_count=count)
        for event in events:
            candidate = request.candidates.add(
                event_id=event.id, category_ids=[category.id for category in event.categories]
            )
            candidate.starts_at.FromDatetime(event.event_date)

        async with grpc.aio.insecure_channel(settings.recommendation_grpc_target) as channel:
            response = await RecommendationServiceStub(channel).GetRecommendations(
                request, timeout=settings.recommendation_grpc_timeout_seconds
            )

        by_id = {event.id: event for event in events}
        return [
            RecommendationOut(event=EventOut.model_validate(by_id[item.event_id]), score=item.score)
            for item in response.recommendations
            if item.event_id in by_id
        ]

import unittest
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

import grpc
from fastapi.testclient import TestClient
from sqlalchemy import create_engine

from app.api.deps import get_current_user, get_session
from app.api.routers.recommendations import get_recommendation_stub
from app.grpc_client.recommendations_pb2 import GetRecommendationsResponse
from app.main import app
from app.repositories.event import EventRepository
from app.schemas.catalog import EventOut


def event_card(event_id):
    return EventOut(
        id=event_id, title=f"Event {event_id}", description=None, price=None,
        event_date="2030-01-01T10:00:00Z", status="SCHEDULED", organizer=None, categories=[],
        location={"id": 1, "name": "Hall", "address": "Street", "capacity": None},
    )


class RecommendationTests(unittest.TestCase):
    def setUp(self):
        engine = create_engine("sqlite://", connect_args={"check_same_thread": False})
        self.addCleanup(engine.dispose)
        conn = engine.connect()
        self.addCleanup(conn.close)
        conn.exec_driver_sql("CREATE TABLE bookings (user_id INT, event_id INT, status TEXT)")
        conn.exec_driver_sql("CREATE TABLE event_categories (event_id INT, category_id INT)")
        conn.exec_driver_sql(
            "INSERT INTO bookings VALUES "
            "(7, 1, 'ATTENDED'), (7, 2, 'ATTENDED'), (7, 3, 'BOOKED'), "
            "(7, 3, 'CANCELLED'), (8, 3, 'ATTENDED')"
        )
        conn.exec_driver_sql("INSERT INTO event_categories VALUES (1, 10), (1, 20), (2, 20), (3, 30)")

        self.session = SimpleNamespace(execute=AsyncMock(side_effect=conn.execute))
        self.user = SimpleNamespace(id=7)
        self.rpc = AsyncMock(return_value=GetRecommendationsResponse())
        self.stub = SimpleNamespace(GetRecommendations=self.rpc)
        app.dependency_overrides.update({
            get_current_user: lambda: self.user,
            get_session: lambda: self.session,
            get_recommendation_stub: lambda: self.stub,
        })
        self.addCleanup(app.dependency_overrides.clear)
        self.client = TestClient(app).__enter__()
        self.addCleanup(self.client.__exit__, None, None, None)

    def test_stats_and_response_order(self):
        self.rpc.return_value = GetRecommendationsResponse(recommendations=[
            {"event_id": 42, "score": 3},
            {"event_id": 999, "score": 2},
            {"event_id": 16, "score": 1},
        ])
        with patch.object(EventRepository, "get_available_many", return_value=[event_card(16), event_card(42)]) as get_events:
            response = self.client.get("/api/recommendations?limit=3")
        self.assertEqual(response.status_code, 200)
        self.assertEqual([(row["event"]["id"], row["score"]) for row in response.json()], [(42, 3), (16, 1)])
        get_events.assert_awaited_once_with({16, 42, 999})
        request = self.rpc.await_args.args[0]
        self.assertEqual(request.limit, 3)
        self.assertEqual(
            [(stat.category_id, stat.visit_count) for stat in request.category_stats],
            [(10, 1), (20, 2)],
        )
        self.assertEqual(set(request.DESCRIPTOR.fields_by_name), {"category_stats", "limit"})
        self.assertGreater(self.rpc.await_args.kwargs["timeout"], 0)

    def test_empty_history_and_empty_reply(self):
        self.user.id = 99
        with patch.object(EventRepository, "get_available_many") as get_events:
            response = self.client.get("/api/recommendations")
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.json(), [])
        self.assertEqual(list(self.rpc.await_args.args[0].category_stats), [])
        get_events.assert_not_awaited()

    def test_unavailable_grpc_returns_503(self):
        self.rpc.side_effect = grpc.aio.AioRpcError(
            grpc.StatusCode.UNAVAILABLE, grpc.aio.Metadata(), grpc.aio.Metadata()
        )
        response = self.client.get("/api/recommendations")
        self.assertEqual(response.status_code, 503)

    def test_invalid_limit_skips_rpc(self):
        self.assertEqual(self.client.get("/api/recommendations?limit=0").status_code, 422)
        self.rpc.assert_not_awaited()

    def test_token_is_required(self):
        del app.dependency_overrides[get_current_user]
        self.assertEqual(self.client.get("/api/recommendations").status_code, 401)
        self.rpc.assert_not_awaited()

import unittest
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

import grpc
from fastapi.testclient import TestClient

from app.api.deps import get_current_user, get_recommendation_stub, get_session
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
        self.session = SimpleNamespace()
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

    def test_user_id_and_response_order(self):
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
        self.assertEqual(request.user_id, 7)
        self.assertEqual(set(request.DESCRIPTOR.fields_by_name), {"user_id", "limit"})
        self.assertGreater(self.rpc.await_args.kwargs["timeout"], 0)

    def test_empty_reply(self):
        self.user.id = 99
        with patch.object(EventRepository, "get_available_many") as get_events:
            response = self.client.get("/api/recommendations")
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.json(), [])
        self.assertEqual(self.rpc.await_args.args[0].user_id, 99)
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

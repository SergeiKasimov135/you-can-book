from typing import Annotated

import grpc
from fastapi import APIRouter, Depends, HTTPException, Query, Request, status

from app.api.deps import CurrentUser, DbSession
from app.grpc_client.recommendations_pb2_grpc import RecommendationServiceStub
from app.schemas.recommendations import RecommendationOut
from app.services.recommendation_service import RecommendationService

router = APIRouter(prefix="/recommendations", tags=["recommendations"])


def get_recommendation_stub(request: Request) -> RecommendationServiceStub:
    return request.app.state.recommendation_stub


@router.get("", response_model=list[RecommendationOut])
async def get_recommendations(
    user: CurrentUser,
    session: DbSession,
    stub: Annotated[RecommendationServiceStub, Depends(get_recommendation_stub)],
    limit: int = Query(default=10, ge=1, le=50),
):
    try:
        return await RecommendationService(session, stub).get_recommendations(user.id, limit)
    except grpc.aio.AioRpcError as exc:
        raise HTTPException(
            status.HTTP_503_SERVICE_UNAVAILABLE, "Сервис рекомендаций временно недоступен"
        ) from exc

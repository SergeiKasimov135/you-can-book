import grpc
from fastapi import APIRouter, HTTPException, Query, status

from app.api.deps import CurrentUser, DbSession
from app.schemas.recommendations import RecommendationOut
from app.services.recommendation_service import RecommendationService

router = APIRouter(prefix="/recommendations", tags=["recommendations"])


@router.get("", response_model=list[RecommendationOut])
async def get_recommendations(
    user: CurrentUser, session: DbSession, limit: int = Query(default=10, ge=1, le=50)
):
    try:
        return await RecommendationService(session).get_recommendations(user.id, limit)
    except grpc.aio.AioRpcError as exc:
        raise HTTPException(
            status.HTTP_503_SERVICE_UNAVAILABLE, "Сервис рекомендаций временно недоступен"
        ) from exc

import grpc
from fastapi import APIRouter, HTTPException, Query, status

from app.api.deps import CurrentUser, Recommendations
from app.schemas.recommendations import RecommendationOut

router = APIRouter(prefix="/recommendations", tags=["recommendations"])


@router.get("", response_model=list[RecommendationOut])
async def get_recommendations(
    user: CurrentUser,
    recommendations: Recommendations,
    limit: int = Query(default=10, ge=1, le=50),
):
    try:
        return await recommendations.get_recommendations(user.id, limit)
    except grpc.aio.AioRpcError as exc:
        raise HTTPException(
            status.HTTP_503_SERVICE_UNAVAILABLE, "Сервис рекомендаций временно недоступен"
        ) from exc

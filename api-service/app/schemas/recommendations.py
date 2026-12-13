from pydantic import BaseModel

from app.schemas.catalog import EventOut


class RecommendationOut(BaseModel):
    event: EventOut
    score: int

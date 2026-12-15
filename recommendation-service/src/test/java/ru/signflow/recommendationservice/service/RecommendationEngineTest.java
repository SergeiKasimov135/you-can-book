package ru.signflow.recommendationservice.service;

import org.junit.jupiter.api.Test;
import ru.signflow.recommendationservice.grpc.Recommendation;
import ru.signflow.recommendationservice.model.EventCandidate;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RecommendationEngineTest {

    @Test
    void shouldRankCandidatesAndApplyLimit() {
        RecommendationEngine engine = new RecommendationEngine();

        List<EventCandidate> candidates = List.of(
                event(1, 7, "2030-11-10T18:00:00Z"),
                event(3, 12, "2030-11-01T18:00:00Z"),
                event(4, 7, "2030-11-05T18:00:00Z"),
                event(2, 7, "2030-11-05T18:00:00Z")
        );

        List<Recommendation> result = engine.recommend(Map.of(7L, 3L, 12L, 1L), candidates, 3);

        assertEquals(
                List.of(2L, 4L, 1L),
                result.stream().map(Recommendation::getEventId).toList()
        );

        assertEquals(
                List.of(3L, 3L, 3L),
                result.stream().map(Recommendation::getScore).toList()
        );
    }

    @Test
    void emptyHistoryIncludesUncategorizedEventsInDateOrder() {
        var first = new EventCandidate(9, List.of(), Instant.EPOCH);
        var second = event(2, 7, "2030-11-05T18:00:00Z");
        var result = new RecommendationEngine().recommend(Map.of(), List.of(second, first), 2);
        assertEquals(List.of(9L, 2L), result.stream().map(Recommendation::getEventId).toList());
        assertEquals(List.of(0L, 0L), result.stream().map(Recommendation::getScore).toList());
    }

    private static EventCandidate event(
            long id,
            long categoryId,
            String startsAt
    ) {
        Instant instant = Instant.parse(startsAt);

        return new EventCandidate(id, List.of(categoryId), instant);
    }
}

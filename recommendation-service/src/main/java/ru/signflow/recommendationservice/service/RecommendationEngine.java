package ru.signflow.recommendationservice.service;

import org.springframework.stereotype.Service;
import ru.signflow.recommendationservice.grpc.Recommendation;
import ru.signflow.recommendationservice.model.EventCandidate;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class RecommendationEngine {

    private record ScoredEvent(EventCandidate eventCandidate, long score) {
    }

    private long calculateScore(EventCandidate eventCandidate, Map<Long, Long> visitsByCategory) {
        long score = 0;

        Set<Long> categoryIds = new HashSet<>(eventCandidate.categoryIds());
        for (long categoryId : categoryIds) {
            long visits = visitsByCategory.getOrDefault(categoryId, 0L);
            score += visits;
        }

        return score;
    }

    public List<Recommendation> recommend(Map<Long, Long> visitsByCategory,
                                          List<EventCandidate> candidates, int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("Limit must be greater than zero");
        }

        List<ScoredEvent> scoredEvents = new ArrayList<>();
        for (EventCandidate candidate : candidates) {
            scoredEvents.add(new ScoredEvent(
                    candidate, calculateScore(candidate, visitsByCategory))
            );
        }

        Comparator<ScoredEvent> ranking = Comparator
                .comparingLong(ScoredEvent::score)
                .reversed()
                .thenComparing(item -> item.eventCandidate().startsAt())
                .thenComparingLong(item -> item.eventCandidate().eventId());
        scoredEvents.sort(ranking);

        int resultSize = Math.min(limit, scoredEvents.size());
        List<Recommendation> recommendations = new ArrayList<>(resultSize);

        for (int i = 0; i < resultSize; ++i) {
            ScoredEvent item = scoredEvents.get(i);

            recommendations.add(Recommendation.newBuilder()
                    .setEventId(item.eventCandidate().eventId())
                    .setScore(item.score())
                    .build());
        }

        return recommendations;
    }
}

package ru.signflow.recommendationservice.model;

import java.time.Instant;
import java.util.List;

public record EventCandidate(long eventId, List<Long> categoryIds, Instant startsAt) {

    public EventCandidate {
        categoryIds = List.copyOf(categoryIds);
    }
}

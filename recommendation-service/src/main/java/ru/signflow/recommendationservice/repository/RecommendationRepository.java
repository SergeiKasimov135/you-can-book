package ru.signflow.recommendationservice.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import ru.signflow.recommendationservice.model.EventCandidate;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Repository
public class RecommendationRepository {

    private final JdbcTemplate jdbc;

    public RecommendationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<Long, Long> visitsByCategory(long userId) {
        Map<Long, Long> visits = new HashMap<>();
        jdbc.query("""
                SELECT category_id, visit_count
                FROM public.recommendation_user_stats
                WHERE user_id = ?
                """, row -> {
            visits.put(row.getLong("category_id"), row.getLong("visit_count"));
        }, userId);
        return visits;
    }

    public List<EventCandidate> getCandidates() {
        return jdbc.query("""
                SELECT event_id, category_ids, starts_at
                FROM public.recommendation_candidates
                """, (row, index) -> new EventCandidate(
                row.getLong("event_id"),
                Arrays.asList((Long[]) row.getArray("category_ids").getArray()),
                row.getTimestamp("starts_at").toInstant()
        ));
    }
}

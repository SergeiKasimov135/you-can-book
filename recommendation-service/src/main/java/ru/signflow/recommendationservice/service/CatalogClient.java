package ru.signflow.recommendationservice.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import ru.signflow.recommendationservice.model.EventCandidate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
public class CatalogClient {

    private static final int PAGE_SIZE = 100;

    private final String apiBaseUrl;
    private final JsonMapper jsonMapper;
    private final HttpClient httpClient;

    public CatalogClient(
            @Value("${recommendation.catalog.api-base-url}") String apiBaseUrl,
            JsonMapper jsonMapper
    ) {
        this.apiBaseUrl = apiBaseUrl.replaceAll("/+$", "");
        this.jsonMapper = jsonMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
    }

    public List<EventCandidate> getCandidates() {
        List<EventCandidate> candidates = new ArrayList<>();
        int offset = 0;

        while (true) {
            JsonNode events = fetchPage(offset);
            if (!events.isArray()) {
                throw new CatalogClientException("API service returned a non-array event catalog");
            }

            for (JsonNode event : events) {
                candidates.add(toCandidate(event));
            }

            if (events.size() < PAGE_SIZE) {
                return candidates;
            }
            offset += PAGE_SIZE;
        }
    }

    private JsonNode fetchPage(int offset) {
        URI uri = URI.create(apiBaseUrl + "/api/events?include_past=false&offset=" + offset
                + "&limit=" + PAGE_SIZE);
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(5))
                .header("Accept", "application/json")
                .GET()
                .build();

        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new CatalogClientException(
                        "API service returned HTTP " + response.statusCode() + " for event catalog"
                );
            }
            try {
                return jsonMapper.readTree(response.body());
            } catch (RuntimeException e) {
                throw new CatalogClientException("API service returned invalid JSON for event catalog", e);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CatalogClientException("Interrupted while requesting event catalog", e);
        } catch (IOException e) {
            throw new CatalogClientException("Could not request or parse event catalog", e);
        }
    }

    private EventCandidate toCandidate(JsonNode event) {
        JsonNode id = event.path("id");
        JsonNode eventDate = event.path("event_date");
        JsonNode status = event.path("status");
        JsonNode categories = event.path("categories");

        if (!id.isIntegralNumber() || id.asLong() <= 0
                || !eventDate.isString()
                || !status.isString()
                || !categories.isArray()) {
            throw new CatalogClientException("API service returned an event with an invalid shape");
        }

        if (!"SCHEDULED".equals(status.asString())) {
            throw new CatalogClientException("API service returned a non-scheduled event in the catalog");
        }

        OffsetDateTime startsAt;
        try {
            startsAt = OffsetDateTime.parse(eventDate.asString());
        } catch (RuntimeException e) {
            throw new CatalogClientException("API service returned an invalid event_date", e);
        }

        List<Long> categoryIds = new ArrayList<>();

        for (JsonNode category : categories) {
            JsonNode categoryId = category.path("id");
            if (!categoryId.isIntegralNumber() || categoryId.asLong() <= 0) {
                throw new CatalogClientException("API service returned an invalid event category");
            }
            categoryIds.add(categoryId.asLong());
        }

        return new EventCandidate(id.asLong(), categoryIds, startsAt.toInstant());
    }

    public static class CatalogClientException extends RuntimeException {
        public CatalogClientException(String message) {
            super(message);
        }

        public CatalogClientException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}

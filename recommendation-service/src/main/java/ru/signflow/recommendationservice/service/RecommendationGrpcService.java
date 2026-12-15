package ru.signflow.recommendationservice.service;

import build.buf.protovalidate.ValidationResult;
import build.buf.protovalidate.Validator;
import build.buf.protovalidate.exceptions.ValidationException;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import ru.signflow.recommendationservice.grpc.GetRecommendationsRequest;
import ru.signflow.recommendationservice.grpc.GetRecommendationsResponse;
import ru.signflow.recommendationservice.grpc.RecommendationServiceGrpc;
import ru.signflow.recommendationservice.model.EventCandidate;
import ru.signflow.recommendationservice.repository.RecommendationRepository;

import java.util.List;
import java.util.Map;

@Service
public class RecommendationGrpcService extends RecommendationServiceGrpc.RecommendationServiceImplBase {

    private static final Logger log = LoggerFactory.getLogger(RecommendationGrpcService.class);

    private final RecommendationEngine engine;
    private final RecommendationRepository repository;
    private final Validator validator;

    public RecommendationGrpcService(
            RecommendationEngine engine,
            RecommendationRepository repository,
            Validator validator
    ) {
        this.engine = engine;
        this.repository = repository;
        this.validator = validator;
    }

    @Override
    public void getRecommendations(GetRecommendationsRequest request,
                                   StreamObserver<GetRecommendationsResponse> responseObserver) {
        ValidationResult requestValidation;
        try {
            requestValidation = validator.validate(request);
        } catch (ValidationException | RuntimeException e) {
            log.error("Failed to validate recommendation request", e);
            responseObserver.onError(Status.INTERNAL
                    .withDescription("Failed to validate recommendation request")
                    .asRuntimeException());
            return;
        }

        if (!requestValidation.isSuccess()) {
            responseObserver.onError(Status.INVALID_ARGUMENT
                    .withDescription(requestValidation.toString())
                    .asRuntimeException());
            return;
        }

        List<EventCandidate> candidates;
        Map<Long, Long> visits;
        try {
            visits = repository.visitsByCategory(request.getUserId());
            candidates = repository.getCandidates();
        } catch (DataAccessException e) {
            log.error("Failed to read recommendation views", e);
            responseObserver.onError(Status.UNAVAILABLE
                    .withDescription("Recommendation data unavailable")
                    .asRuntimeException());
            return;
        }

        GetRecommendationsResponse response;
        try {
            response = GetRecommendationsResponse.newBuilder()
                    .addAllRecommendations(engine.recommend(visits, candidates, request.getLimit()))
                    .build();
        } catch (RuntimeException e) {
            log.error("Failed to calculate recommendations", e);
            responseObserver.onError(Status.INTERNAL
                    .withDescription("Failed to calculate recommendations")
                    .asRuntimeException());
            return;
        }

        responseObserver.onNext(response);
        responseObserver.onCompleted();
    }
}

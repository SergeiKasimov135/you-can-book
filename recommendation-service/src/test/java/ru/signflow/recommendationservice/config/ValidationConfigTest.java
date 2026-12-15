package ru.signflow.recommendationservice.config;

import build.buf.protovalidate.ValidationResult;
import build.buf.protovalidate.Validator;
import build.buf.protovalidate.ValidatorFactory;
import build.buf.protovalidate.exceptions.ValidationException;
import com.google.protobuf.Message;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import ru.signflow.recommendationservice.grpc.GetRecommendationsRequest;
import ru.signflow.recommendationservice.grpc.GetRecommendationsResponse;
import ru.signflow.recommendationservice.grpc.Recommendation;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.params.provider.Arguments.arguments;

class ValidationConfigTest {

    private final Validator validator =
            ValidatorFactory.newBuilder().build();

    @ParameterizedTest(name = "{0}")
    @MethodSource("validationCases")
    void shouldValidateMessage(String scenario, Message message, boolean expectedValid) throws ValidationException {
        ValidationResult result = validator.validate(message);

        assertEquals(
                expectedValid,
                result.isSuccess(),
                () -> scenario + ": " + result
        );
    }

    static Stream<Arguments> validationCases() {
        return Stream.of(
                arguments("Нет пользователя", request().clearUserId().build(), false),
                arguments("Отрицательный ID", request().setUserId(-1).build(), false),
                arguments("Корректный запрос", request().build(), true),
                arguments("Минимальный положительный limit",
                        request().setLimit(1).build(), true),
                arguments("Нулевой limit",
                        request().setLimit(0).build(), false),
                arguments("Отрицательный limit",
                        request().setLimit(-1).build(), false),

                arguments("Корректная рекомендация", recommendation(1, 5), true),
                arguments("Нулевой балл допустим", recommendation(1, 0), true),
                arguments("Нулевой ID рекомендации", recommendation(0, 5), false),
                arguments("Отрицательный ID рекомендации",
                        recommendation(-1, 5), false),
                arguments("Отрицательный балл", recommendation(1, -1), false),


                arguments("Пустой ответ",
                        GetRecommendationsResponse.getDefaultInstance(), true),
                arguments("Корректный ответ",
                        GetRecommendationsResponse.newBuilder()
                                .addRecommendations(recommendation(1, 5))
                                .addRecommendations(recommendation(2, 0))
                                .build(), true),
                arguments("Некорректная рекомендация внутри ответа",
                        GetRecommendationsResponse.newBuilder()
                                .addRecommendations(recommendation(1, 5))
                                .addRecommendations(recommendation(2, -1))
                                .build(), false)
        );
    }

    private static GetRecommendationsRequest.Builder request() {
        return GetRecommendationsRequest.newBuilder()
                .setUserId(7)
                .setLimit(3);
    }

    private static Recommendation recommendation(long eventId, long score) {
        return Recommendation.newBuilder()
                .setEventId(eventId)
                .setScore(score)
                .build();
    }
}

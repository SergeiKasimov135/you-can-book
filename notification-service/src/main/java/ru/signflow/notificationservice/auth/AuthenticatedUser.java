package ru.signflow.notificationservice.auth;

import java.time.Instant;

public record AuthenticatedUser(long userId, Instant expiresAt) {
}

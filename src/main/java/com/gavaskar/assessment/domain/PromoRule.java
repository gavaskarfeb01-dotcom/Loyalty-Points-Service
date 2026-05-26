package com.gavaskar.assessment.domain;

import java.time.Instant;

public record PromoRule(double bonusMultiplier, Instant expiresAt) {
}

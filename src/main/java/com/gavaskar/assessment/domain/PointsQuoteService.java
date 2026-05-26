package com.gavaskar.assessment.domain;

import com.gavaskar.assessment.client.FxClient;
import com.gavaskar.assessment.client.PromoClient;
import io.vertx.core.Future;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;

public class PointsQuoteService {
    private static final int POINTS_CAP = 50_000;
    private static final Set<String> SUPPORTED_CURRENCIES = Set.of("AED", "USD", "EUR", "GBP");

    private final FxClient fxClient;
    private final PromoClient promoClient;

    public PointsQuoteService(FxClient fxClient, PromoClient promoClient) {
        this.fxClient = fxClient;
        this.promoClient = promoClient;
    }

    public Future<JsonObject> quote(JsonObject request) {
        ValidatedRequest validated = validate(request);

        Future<Double> fx = fxClient.rateFor(validated.currency());
        Future<PromoOutcome> promo = promoClient.ruleFor(validated.promoCode())
                .map(rule -> new PromoOutcome(rule.orElse(null), false))
                .recover(error -> Future.succeededFuture(new PromoOutcome(null, true)));

        return fx.compose(rate -> promo.map(outcome -> calculate(validated, rate, outcome)));
    }

    private JsonObject calculate(ValidatedRequest request, double fxRate, PromoOutcome promoOutcome) {
        int basePoints = request.fareAmount()
                .multiply(BigDecimal.valueOf(fxRate))
                .setScale(0, RoundingMode.DOWN)
                .intValue();
        int tierBonus = (int) Math.floor(basePoints * request.customerTier().multiplier());
        int promoBonus = promoOutcome.rule() == null ? 0 : (int) Math.floor(basePoints * promoOutcome.rule().bonusMultiplier());
        int uncappedTotal = basePoints + tierBonus + promoBonus;
        int totalPoints = Math.min(POINTS_CAP, uncappedTotal);

        JsonArray warnings = new JsonArray();
        if (promoOutcome.timedOut()) {
            warnings.add("PROMO_UNAVAILABLE");
        }
        if (promoOutcome.rule() != null && expiresSoon(promoOutcome.rule().expiresAt())) {
            warnings.add("PROMO_EXPIRES_SOON");
        }
        if (uncappedTotal > POINTS_CAP) {
            warnings.add("POINTS_CAPPED");
        }

        return new JsonObject()
                .put("basePoints", basePoints)
                .put("tierBonus", tierBonus)
                .put("promoBonus", promoBonus)
                .put("totalPoints", totalPoints)
                .put("effectiveFxRate", fxRate)
                .put("warnings", warnings);
    }

    private boolean expiresSoon(Instant expiresAt) {
        Duration untilExpiry = Duration.between(Instant.now(), expiresAt);
        return !untilExpiry.isNegative() && untilExpiry.compareTo(Duration.ofDays(7)) <= 0;
    }

    private ValidatedRequest validate(JsonObject request) {
        if (request == null) {
            throw new IllegalArgumentException("request body is required");
        }
        BigDecimal fare = new BigDecimal(String.valueOf(request.getValue("fareAmount", "0")));
        if (fare.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("fareAmount must be greater than zero");
        }

        String currency = request.getString("currency", "").toUpperCase();
        if (!SUPPORTED_CURRENCIES.contains(currency)) {
            throw new IllegalArgumentException("currency is not supported");
        }

        CabinClass cabinClass;
        try {
            cabinClass = CabinClass.valueOf(request.getString("cabinClass", ""));
        } catch (RuntimeException ignored) {
            throw new IllegalArgumentException("cabinClass is invalid");
        }

        CustomerTier tier;
        try {
            tier = CustomerTier.valueOf(request.getString("customerTier", "NONE"));
        } catch (RuntimeException ignored) {
            throw new IllegalArgumentException("customerTier is invalid");
        }

        return new ValidatedRequest(fare, currency, cabinClass, tier, request.getString("promoCode"));
    }
}

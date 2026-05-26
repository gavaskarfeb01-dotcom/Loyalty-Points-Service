package com.gavaskar.assessment.client;

import com.gavaskar.assessment.domain.PromoRule;
import io.vertx.core.Future;
import io.vertx.ext.web.client.WebClient;

import java.time.Instant;
import java.util.Optional;

public class PromoClient {
    private final WebClient webClient;
    private final String baseUrl;

    public PromoClient(WebClient webClient, String baseUrl) {
        this.webClient = webClient;
        this.baseUrl = baseUrl;
    }

    public Future<Optional<PromoRule>> ruleFor(String promoCode) {
        if (promoCode == null || promoCode.isBlank()) {
            return Future.succeededFuture(Optional.empty());
        }

        return webClient.getAbs(baseUrl + "/promos/" + promoCode)
                .timeout(250)
                .send()
                .compose(response -> {
                    if (response.statusCode() == 404) {
                        return Future.succeededFuture(Optional.empty());
                    }
                    if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        return Future.failedFuture("Promo returned HTTP " + response.statusCode());
                    }
                    var json = response.bodyAsJsonObject();
                    return Future.succeededFuture(Optional.of(new PromoRule(
                            json.getDouble("bonusMultiplier", 0.0),
                            Instant.parse(json.getString("expiresAt"))
                    )));
                });
    }
}

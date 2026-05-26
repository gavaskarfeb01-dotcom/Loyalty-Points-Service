package com.gavaskar.assessment.client;

import io.vertx.core.Future;
import io.vertx.ext.web.client.WebClient;

public class FxClient {
    private final WebClient webClient;
    private final String baseUrl;

    public FxClient(WebClient webClient, String baseUrl) {
        this.webClient = webClient;
        this.baseUrl = baseUrl;
    }

    public Future<Double> rateFor(String currency) {
        return rateFor(currency, 1);
    }

    private Future<Double> rateFor(String currency, int attempt) {
        return webClient.getAbs(baseUrl + "/fx/" + currency)
                .timeout(500)
                .send()
                .compose(response -> {
                    if (response.statusCode() >= 200 && response.statusCode() < 300) {
                        return Future.succeededFuture(response.bodyAsJsonObject().getDouble("rate"));
                    }
                    return Future.failedFuture("FX returned HTTP " + response.statusCode());
                })
                .recover(error -> attempt < 3 ? rateFor(currency, attempt + 1) : Future.failedFuture(error));
    }
}

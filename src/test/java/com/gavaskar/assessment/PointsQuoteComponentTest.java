package com.gavaskar.assessment;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import io.vertx.core.Future;
import io.vertx.core.DeploymentOptions;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.client.HttpResponse;
import io.vertx.ext.web.client.WebClient;
import io.vertx.junit5.VertxExtension;
import io.vertx.junit5.VertxTestContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(VertxExtension.class)
class PointsQuoteComponentTest {
    @RegisterExtension
    static WireMockExtension fx = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @RegisterExtension
    static WireMockExtension promo = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private int appPort;

    @BeforeEach
    void startApp(Vertx vertx, VertxTestContext testContext) {
        appPort = 10_000 + (int) (Math.random() * 20_000);
        DeploymentOptions options = new DeploymentOptions().setConfig(new JsonObject()
                .put("httpPort", appPort)
                .put("fxServiceUrl", fx.baseUrl())
                .put("promoServiceUrl", promo.baseUrl()));
        vertx.deployVerticle(new PointsQuoteVerticle(), options).onComplete(testContext.succeedingThenComplete());
    }

    @Test
    void returnsQuoteWithTierPromoAndExpiryWarning(Vertx vertx, VertxTestContext testContext) {
        fx.stubFor(get("/fx/USD").willReturn(okJson("{\"rate\":3.67}")));
        promo.stubFor(get("/promos/SUMMER25").willReturn(okJson("{\"bonusMultiplier\":0.25,\"expiresAt\":\"" + Instant.now().plus(2, ChronoUnit.DAYS) + "\"}")));

        quote(vertx, validRequest())
                .onComplete(testContext.succeeding(response -> testContext.verify(() -> {
                    assertThat(response.statusCode()).isEqualTo(200);
                    assertThat(response.getHeader("content-type")).contains("application/json");
                    assertThat(response.getHeader("X-Request-Id")).isEqualTo("component-test");
                    JsonObject body = response.bodyAsJsonObject();
                    assertThat(body.getInteger("basePoints")).isEqualTo(4530);
                    assertThat(body.getInteger("tierBonus")).isEqualTo(679);
                    assertThat(body.getInteger("promoBonus")).isEqualTo(1132);
                    assertThat(body.getInteger("totalPoints")).isEqualTo(6341);
                    assertThat(body.getJsonArray("warnings").getList()).containsExactly("PROMO_EXPIRES_SOON");
                    testContext.completeNow();
                })));
    }

    @Test
    void retriesFxBeforeSucceeding(Vertx vertx, VertxTestContext testContext) {
        fx.stubFor(get("/fx/USD")
                .inScenario("retry")
                .whenScenarioStateIs("Started")
                .willReturn(serverError())
                .willSetStateTo("second"));
        fx.stubFor(get("/fx/USD")
                .inScenario("retry")
                .whenScenarioStateIs("second")
                .willReturn(okJson("{\"rate\":1.0}")));
        promo.stubFor(get("/promos/SUMMER25").willReturn(notFound()));

        quote(vertx, validRequest())
                .onComplete(testContext.succeeding(response -> testContext.verify(() -> {
                    assertThat(response.statusCode()).isEqualTo(200);
                    assertThat(response.bodyAsJsonObject().getInteger("basePoints")).isEqualTo(1234);
                    fx.verify(2, getRequestedFor(urlEqualTo("/fx/USD")));
                    testContext.completeNow();
                })));
    }

    @Test
    void capsTotalPointsAndAddsWarning(Vertx vertx, VertxTestContext testContext) {
        fx.stubFor(get("/fx/EUR").willReturn(okJson("{\"rate\":4.0}")));
        promo.stubFor(get("/promos/BIG").willReturn(okJson("{\"bonusMultiplier\":0.50,\"expiresAt\":\"" + Instant.now().plus(30, ChronoUnit.DAYS) + "\"}")));

        JsonObject request = validRequest().put("fareAmount", 20000).put("currency", "EUR").put("customerTier", "PLATINUM").put("promoCode", "BIG");
        quote(vertx, request)
                .onComplete(testContext.succeeding(response -> testContext.verify(() -> {
                    assertThat(response.statusCode()).isEqualTo(200);
                    assertThat(response.bodyAsJsonObject().getInteger("totalPoints")).isEqualTo(50_000);
                    assertThat(response.bodyAsJsonObject().getJsonArray("warnings").getList()).contains("POINTS_CAPPED");
                    testContext.completeNow();
                })));
    }

    @Test
    void handlesPromoTimeoutWithoutFailingQuote(Vertx vertx, VertxTestContext testContext) {
        fx.stubFor(get("/fx/USD").willReturn(okJson("{\"rate\":1.0}")));
        promo.stubFor(get("/promos/SUMMER25").willReturn(aResponse().withFixedDelay(600).withBody("{}")));

        quote(vertx, validRequest())
                .onComplete(testContext.succeeding(response -> testContext.verify(() -> {
                    assertThat(response.statusCode()).isEqualTo(200);
                    assertThat(response.bodyAsJsonObject().getInteger("promoBonus")).isZero();
                    assertThat(response.bodyAsJsonObject().getJsonArray("warnings").getList()).contains("PROMO_UNAVAILABLE");
                    testContext.completeNow();
                })));
    }

    @Test
    void rejectsInvalidRequests(Vertx vertx, VertxTestContext testContext) {
        quote(vertx, validRequest().put("fareAmount", -1))
                .onComplete(testContext.succeeding(response -> testContext.verify(() -> {
                    assertThat(response.statusCode()).isEqualTo(400);
                    assertThat(response.bodyAsJsonObject().getString("error")).contains("fareAmount");
                    testContext.completeNow();
                })));
    }

    @Test
    void rejectsInvalidCabinAndCurrency(Vertx vertx, VertxTestContext testContext) {
        quote(vertx, validRequest().put("currency", "BTC"))
                .onComplete(testContext.succeeding(first -> testContext.verify(() -> {
                    assertThat(first.statusCode()).isEqualTo(400);
                    quote(vertx, validRequest().put("cabinClass", "GARAGE"))
                            .onComplete(testContext.succeeding(second -> testContext.verify(() -> {
                                assertThat(second.statusCode()).isEqualTo(400);
                                testContext.completeNow();
                            })));
                })));
    }

    private Future<HttpResponse<Buffer>> quote(Vertx vertx, JsonObject body) {
        return WebClient.create(vertx)
                .post(appPort, "localhost", "/v1/points/quote")
                .putHeader("content-type", "application/json")
                .putHeader("X-Request-Id", "component-test")
                .sendJsonObject(body);
    }

    private JsonObject validRequest() {
        return new JsonObject()
                .put("fareAmount", 1234.50)
                .put("currency", "USD")
                .put("cabinClass", "ECONOMY")
                .put("customerTier", "SILVER")
                .put("promoCode", "SUMMER25");
    }
}

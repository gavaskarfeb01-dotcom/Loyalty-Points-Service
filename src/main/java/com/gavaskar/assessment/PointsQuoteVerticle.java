package com.gavaskar.assessment;

import com.gavaskar.assessment.client.FxClient;
import com.gavaskar.assessment.client.PromoClient;
import com.gavaskar.assessment.domain.PointsQuoteService;
import io.vertx.core.AbstractVerticle;
import io.vertx.core.Promise;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.client.WebClient;
import io.vertx.ext.web.handler.BodyHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;

public class PointsQuoteVerticle extends AbstractVerticle {
    private static final Logger log = LoggerFactory.getLogger(PointsQuoteVerticle.class);

    @Override
    public void start(Promise<Void> startPromise) {
        WebClient webClient = WebClient.create(vertx);
        String fxUrl = config().getString("fxServiceUrl", envOrDefault("FX_SERVICE_URL", "http://localhost:9001"));
        String promoUrl = config().getString("promoServiceUrl", envOrDefault("PROMO_SERVICE_URL", "http://localhost:9002"));
        int port = config().getInteger("httpPort", Integer.parseInt(envOrDefault("HTTP_PORT", "8080")));

        PointsQuoteService service = new PointsQuoteService(new FxClient(webClient, fxUrl), new PromoClient(webClient, promoUrl));

        Router router = Router.router(vertx);
        router.route().handler(BodyHandler.create());
        router.post("/v1/points/quote").handler(ctx -> quote(ctx, service));
        router.get("/health").handler(ctx -> ctx.response().putHeader("content-type", "application/json").end(new JsonObject().put("status", "UP").encode()));

        vertx.createHttpServer()
                .requestHandler(router)
                .listen(port)
                .onSuccess(server -> {
                    log.info("loyalty-points-service listening on {}", server.actualPort());
                    startPromise.complete();
                })
                .onFailure(startPromise::fail);
    }

    private static void quote(RoutingContext ctx, PointsQuoteService service) {
        String requestId = ctx.request().getHeader("X-Request-Id");
        if (requestId == null || requestId.isBlank()) {
            requestId = UUID.randomUUID().toString();
        }
        String finalRequestId = requestId;
        service.quote(ctx.body().asJsonObject())
                .onSuccess(body -> ctx.response()
                        .setStatusCode(200)
                        .putHeader("content-type", "application/json")
                        .putHeader("X-Request-Id", finalRequestId)
                        .end(body.encode()))
                .onFailure(error -> {
                    int status = error instanceof IllegalArgumentException ? 400 : 502;
                    log.warn("quote failed requestId={} status={} message={}", finalRequestId, status, error.getMessage());
                    ctx.response()
                            .setStatusCode(status)
                            .putHeader("content-type", "application/json")
                            .putHeader("X-Request-Id", finalRequestId)
                            .end(new JsonObject().put("error", error.getMessage()).encode());
                });
    }

    private static String envOrDefault(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}

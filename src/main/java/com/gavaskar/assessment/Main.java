package com.gavaskar.assessment;

import io.vertx.core.Vertx;

public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        Vertx.vertx().deployVerticle(new PointsQuoteVerticle());
    }
}

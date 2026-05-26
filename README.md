# Loyalty Points Quote Service

Vert.x Java implementation for the consultant component-testing assessment.

## Endpoint

`POST /v1/points/quote`

```json
{
  "fareAmount": 1234.50,
  "currency": "USD",
  "cabinClass": "ECONOMY",
  "customerTier": "SILVER",
  "promoCode": "SUMMER25"
}
```

The service validates the request, fetches FX rates with retry, fetches promo rules with timeout resilience, calculates base/tier/promo points, caps totals at 50,000, and returns operational warnings such as `PROMO_EXPIRES_SOON`, `PROMO_UNAVAILABLE`, and `POINTS_CAPPED`.

## Run

```bash
mvn test
mvn verify
mvn exec:java -Dexec.mainClass=com.gavaskar.assessment.Main
```

Configuration is dependency-injected through Vert.x config/env vars:

- `HTTP_PORT` default `8080`
- `FX_SERVICE_URL` default `http://localhost:9001`
- `PROMO_SERVICE_URL` default `http://localhost:9002`

## Component testing

Tests spin up the Vert.x app on a random port and use WireMock for FX and promo dependencies. The suite covers:

- happy-path HTTP status/body/headers
- FX retry
- promo timeout fallback
- near-expiry promo warning
- total-points cap
- validation failures

JaCoCo enforces at least 80% branch coverage during `mvn verify`.

package com.gavaskar.assessment.domain;

import java.math.BigDecimal;

record ValidatedRequest(BigDecimal fareAmount, String currency, CabinClass cabinClass, CustomerTier customerTier, String promoCode) {
}

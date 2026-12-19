package model;

import java.math.BigDecimal;
import java.time.Instant;

public record ConsumptionRecord(Instant timestamp, BigDecimal consumption) {
}

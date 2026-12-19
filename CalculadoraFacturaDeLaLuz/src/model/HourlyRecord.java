package model;

import java.math.BigDecimal;
import java.time.Instant;

public record HourlyRecord(Instant timestamp, BigDecimal consumption, BigDecimal price) {
}

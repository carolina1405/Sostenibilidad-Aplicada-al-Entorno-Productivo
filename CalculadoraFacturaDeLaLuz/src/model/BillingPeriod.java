package model;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.time.temporal.ChronoUnit;

public record BillingPeriod(LocalDate startDateInclusive, LocalDate endDateExclusive, ZoneId zone) {
    public BillingPeriod {
        if (startDateInclusive == null || endDateExclusive == null || zone == null) {
            throw new IllegalArgumentException("el periodo facturado requiere fechas y zona horaria.");
        }
        if (!endDateExclusive.isAfter(startDateInclusive)) {
            throw new IllegalArgumentException("el final del periodo debe ser posterior al inicio.");
        }
    }

    public static BillingPeriod forMonth(YearMonth month, ZoneId zone) {
        return new BillingPeriod(month.atDay(1), month.plusMonths(1).atDay(1), zone);
    }

    public static BillingPeriod observed(List<ConsumptionRecord> readings, ZoneId zone) {
        if (readings == null || readings.isEmpty()) {
            throw new IllegalArgumentException("no hay lecturas para determinar el periodo observado.");
        }
        Instant first = readings.stream().map(ConsumptionRecord::timestamp)
                .min(Comparator.naturalOrder())
                .orElseThrow(() -> new IllegalArgumentException("hay lecturas sin fecha-hora."));
        Instant last = readings.stream().map(ConsumptionRecord::timestamp)
                .max(Comparator.naturalOrder())
                .orElseThrow(() -> new IllegalArgumentException("hay lecturas sin fecha-hora."));
        LocalDate firstDate = first.atZone(zone).toLocalDate();
        LocalDate lastDate = last.atZone(zone).toLocalDate();
        return new BillingPeriod(firstDate, lastDate.plusDays(1), zone);
    }

    public Instant startInclusive() {
        return startDateInclusive.atStartOfDay(zone).toInstant();
    }

    public Instant endExclusive() {
        return endDateExclusive.atStartOfDay(zone).toInstant();
    }

    public long billableDays() {
        return ChronoUnit.DAYS.between(startDateInclusive, endDateExclusive);
    }

    public long expectedHourlyReadings() {
        return Duration.between(startInclusive(), endExclusive()).toHours();
    }

    public LocalDate endDateInclusive() {
        return endDateExclusive.minusDays(1);
    }
}

package service;

import model.ConsumptionRecord;
import model.HourlyRecord;
import model.InvoiceSummary;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

public final class InvoiceCalculator {
    private static final ZoneId SPANISH_ZONE = ZoneId.of("Europe/Madrid");

    public InvoiceSummary calculate(List<ConsumptionRecord> consumptionRecords,
                                    java.util.Map<Instant, BigDecimal> prices,
                                    BigDecimal contractedPower,
                                    BigDecimal powerPrice,
                                    BigDecimal electricityTaxPercent,
                                    BigDecimal meterRentalPerDay,
                                    BigDecimal vatPercent) {
        List<HourlyRecord> records = new ArrayList<>(consumptionRecords.size());
        for (ConsumptionRecord record : consumptionRecords) {
            BigDecimal price = prices.get(record.timestamp());
            if (price == null) {
                throw new InvoiceCalculationException("ESIOS no proporcionó un precio PVPC para "
                        + record.timestamp().atZone(SPANISH_ZONE) + ".");
            }
            records.add(new HourlyRecord(record.timestamp(), record.consumption(), price));
        }

        BigDecimal totalConsumption = BigDecimal.ZERO;
        BigDecimal energyCost = BigDecimal.ZERO;
        for (HourlyRecord record : records) {
            totalConsumption = totalConsumption.add(record.consumption());
            energyCost = energyCost.add(record.consumption().multiply(record.price()));
        }

        Instant first = consumptionRecords.get(0).timestamp();
        Instant last = consumptionRecords.get(consumptionRecords.size() - 1).timestamp();
        Instant lastHourExclusive = last.plusSeconds(3600);
        long days = ChronoUnit.DAYS.between(
                first.atZone(SPANISH_ZONE).toLocalDate(),
                lastHourExclusive.minusSeconds(1).atZone(SPANISH_ZONE).toLocalDate()) + 1;

        BigDecimal powerCost = contractedPower.multiply(powerPrice)
                .multiply(BigDecimal.valueOf(days));
        BigDecimal electricityTax = energyCost.add(powerCost)
                .multiply(electricityTaxPercent.movePointLeft(2));
        BigDecimal meterRental = meterRentalPerDay.multiply(BigDecimal.valueOf(days));
        BigDecimal vat = energyCost.add(powerCost).add(electricityTax).add(meterRental)
                .multiply(vatPercent.movePointLeft(2));
        BigDecimal totalBill = energyCost.add(powerCost).add(electricityTax).add(meterRental).add(vat);
        BigDecimal weightedAverage = totalConsumption.signum() == 0
                ? BigDecimal.ZERO
                : energyCost.divide(totalConsumption, 8, RoundingMode.HALF_UP);

        return new InvoiceSummary(days, List.copyOf(records), totalConsumption, energyCost,
                weightedAverage, powerCost, electricityTax, meterRental, vat, totalBill);
    }
}

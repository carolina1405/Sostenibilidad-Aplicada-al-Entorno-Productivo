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
import java.util.Comparator;
import java.util.List;
import java.util.Map;

public final class InvoiceCalculator {
    private static final ZoneId SPANISH_ZONE = ZoneId.of("Europe/Madrid");
    private static final int MONEY_SCALE = 2;
    private static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

    public InvoiceSummary calculate(List<ConsumptionRecord> consumptionRecords,
                                    Map<Instant, BigDecimal> prices,
                                    BigDecimal contractedPower,
                                    BigDecimal powerPrice,
                                    BigDecimal electricityTaxPercent,
                                    BigDecimal meterRentalPerDay,
                                    BigDecimal vatPercent) {
        if (consumptionRecords == null || consumptionRecords.isEmpty()) {
            throw new InvoiceCalculationException("no hay registros horarios de consumo.");
        }
        if (prices == null) {
            throw new InvoiceCalculationException("no se proporcionó la lista de precios PVPC.");
        }
        requireNonNegative(contractedPower, "la potencia contratada");
        requireNonNegative(powerPrice, "el precio de potencia");
        requireNonNegative(electricityTaxPercent, "el impuesto eléctrico");
        requireNonNegative(meterRentalPerDay, "el alquiler del contador");
        requireNonNegative(vatPercent, "el IVA");

        for (int index = 0; index < consumptionRecords.size(); index++) {
            ConsumptionRecord record = consumptionRecords.get(index);
            if (record == null) {
                throw new InvoiceCalculationException("el registro de consumo "
                        + (index + 1) + " es nulo.");
            }
            if (record.timestamp() == null) {
                throw new InvoiceCalculationException("el registro de consumo "
                        + (index + 1) + " no tiene fecha-hora.");
            }
            requireNonNegative(record.consumption(),
                    "el consumo del registro " + (index + 1));
        }

        List<ConsumptionRecord> orderedRecords = new ArrayList<>(consumptionRecords);
        orderedRecords.sort(Comparator.comparing(ConsumptionRecord::timestamp));
        List<HourlyRecord> records = new ArrayList<>(orderedRecords.size());
        for (ConsumptionRecord record : orderedRecords) {
            BigDecimal price = prices.get(record.timestamp());
            if (price == null) {
                throw new InvoiceCalculationException("ESIOS no proporcionó un precio PVPC para "
                        + record.timestamp().atZone(SPANISH_ZONE) + ".");
            }
            records.add(new HourlyRecord(record.timestamp(), record.consumption(), price));
        }

        BigDecimal totalConsumption = BigDecimal.ZERO;
        BigDecimal rawEnergyCost = BigDecimal.ZERO;
        for (HourlyRecord record : records) {
            totalConsumption = totalConsumption.add(record.consumption());
            rawEnergyCost = rawEnergyCost.add(record.consumption().multiply(record.price()));
        }

        Instant first = orderedRecords.get(0).timestamp();
        Instant last = orderedRecords.get(orderedRecords.size() - 1).timestamp();
        Instant lastHourExclusive = last.plusSeconds(3600);
        long days = ChronoUnit.DAYS.between(
                first.atZone(SPANISH_ZONE).toLocalDate(),
                lastHourExclusive.minusSeconds(1).atZone(SPANISH_ZONE).toLocalDate()) + 1;

        BigDecimal energyCost = money(rawEnergyCost);
        BigDecimal powerCost = money(contractedPower.multiply(powerPrice)
                .multiply(BigDecimal.valueOf(days)));
        BigDecimal electricityTax = money(energyCost.add(powerCost)
                .multiply(electricityTaxPercent.movePointLeft(2)));
        BigDecimal meterRental = money(meterRentalPerDay.multiply(BigDecimal.valueOf(days)));
        BigDecimal vat = money(energyCost.add(powerCost).add(electricityTax).add(meterRental)
                .multiply(vatPercent.movePointLeft(2)));
        BigDecimal totalBill = money(energyCost.add(powerCost).add(electricityTax).add(meterRental).add(vat));
        BigDecimal weightedAverage = totalConsumption.signum() == 0
                ? BigDecimal.ZERO
                : rawEnergyCost.divide(totalConsumption, 8, RoundingMode.HALF_UP);

        return new InvoiceSummary(days, List.copyOf(records), totalConsumption, energyCost,
                weightedAverage, powerCost, electricityTax, meterRental, vat, totalBill);
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(MONEY_SCALE, ROUNDING);
    }

    private static void requireNonNegative(BigDecimal value, String description) {
        if (value == null) {
            throw new InvoiceCalculationException(description + " no puede ser nulo.");
        }
        if (value.signum() < 0) {
            throw new InvoiceCalculationException(description + " no puede ser negativo.");
        }
    }
}

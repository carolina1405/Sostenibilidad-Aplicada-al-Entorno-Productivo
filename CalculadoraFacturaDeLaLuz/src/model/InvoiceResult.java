package model;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public record InvoiceResult(
        BillingPeriod billingPeriod,
        List<HourlyRecord> hourlyRecords,
        BigDecimal totalConsumption,
        BigDecimal rawEnergyCost,
        BigDecimal energyCost,
        Optional<BigDecimal> weightedAverage,
        BigDecimal powerCost,
        BigDecimal electricityTaxBase,
        BigDecimal electricityTax,
        BigDecimal meterRental,
        BigDecimal vatBase,
        BigDecimal vat,
        List<InvoiceLineItem> additionalCharges,
        List<InvoiceLineItem> lines,
        BigDecimal totalBill,
        long expectedHourlyReadings,
        long registeredHourlyReadings,
        List<String> warnings,
        RoundingPolicy roundingPolicy,
        InvoiceMetadata metadata) {

    public InvoiceResult(BillingPeriod billingPeriod,
                        List<HourlyRecord> hourlyRecords,
                        BigDecimal totalConsumption,
                        BigDecimal rawEnergyCost,
                        BigDecimal energyCost,
                        Optional<BigDecimal> weightedAverage,
                        BigDecimal powerCost,
                        BigDecimal electricityTaxBase,
                        BigDecimal electricityTax,
                        BigDecimal meterRental,
                        BigDecimal vatBase,
                        BigDecimal vat,
                        List<InvoiceLineItem> additionalCharges,
                        List<InvoiceLineItem> lines,
                        BigDecimal totalBill,
                        long expectedHourlyReadings,
                        long registeredHourlyReadings,
                        List<String> warnings,
                        RoundingPolicy roundingPolicy) {
        this(billingPeriod, hourlyRecords, totalConsumption, rawEnergyCost, energyCost,
                weightedAverage, powerCost, electricityTaxBase, electricityTax, meterRental,
                vatBase, vat, additionalCharges, lines, totalBill, expectedHourlyReadings,
                registeredHourlyReadings, warnings, roundingPolicy, InvoiceMetadata.legacy());
    }

    public InvoiceResult {
        hourlyRecords = List.copyOf(hourlyRecords);
        weightedAverage = weightedAverage == null ? Optional.empty() : weightedAverage;
        additionalCharges = List.copyOf(additionalCharges);
        lines = List.copyOf(lines);
        warnings = List.copyOf(warnings);
        metadata = metadata == null ? InvoiceMetadata.legacy() : metadata;
    }

    public boolean coverageComplete() {
        return expectedHourlyReadings == registeredHourlyReadings;
    }
}

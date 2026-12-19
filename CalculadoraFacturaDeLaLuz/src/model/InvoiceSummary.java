package model;

import java.math.BigDecimal;
import java.util.List;

public record InvoiceSummary(
        long days,
        List<HourlyRecord> hourlyRecords,
        BigDecimal totalConsumption,
        BigDecimal energyCost,
        BigDecimal weightedAverage,
        BigDecimal powerCost,
        BigDecimal electricityTax,
        BigDecimal meterRental,
        BigDecimal vat,
        BigDecimal totalBill) {
}

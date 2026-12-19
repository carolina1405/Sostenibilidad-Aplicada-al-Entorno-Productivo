package test;

import model.ConsumptionRecord;
import model.InvoiceSummary;
import service.InvoiceCalculator;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

public class InvoiceCalculatorTest {
    public static void main(String[] args) {
        Instant hour = Instant.parse("2026-08-10T10:00:00Z");
        List<ConsumptionRecord> consumption = List.of(
                new ConsumptionRecord(hour, new BigDecimal("2")),
                new ConsumptionRecord(hour.plusSeconds(3600), new BigDecimal("1")));
        Map<Instant, BigDecimal> prices = Map.of(
                hour, new BigDecimal("0.20"),
                hour.plusSeconds(3600), new BigDecimal("0.30"));

        InvoiceSummary summary = new InvoiceCalculator().calculate(
                consumption, prices,
                new BigDecimal("3.45"),
                new BigDecimal("0.078"),
                new BigDecimal("5.1127"),
                new BigDecimal("0.027"),
                new BigDecimal("21"));

        assertEquals(new BigDecimal("3"), summary.totalConsumption(), "consumo total");
        assertEquals(new BigDecimal("0.70"), summary.energyCost(), "coste de energía");
        assertEquals(new BigDecimal("0.23333333"), summary.weightedAverage(), "precio medio");
        assertEquals(1L, summary.days(), "días");
        System.out.println("InvoiceCalculatorTest: OK");
    }

    private static void assertEquals(BigDecimal expected, BigDecimal actual, String label) {
        if (expected.compareTo(actual) != 0) {
            throw new AssertionError(label + ": esperado " + expected + ", obtenido " + actual);
        }
    }

    private static void assertEquals(long expected, long actual, String label) {
        if (expected != actual) {
            throw new AssertionError(label + ": esperado " + expected + ", obtenido " + actual);
        }
    }
}

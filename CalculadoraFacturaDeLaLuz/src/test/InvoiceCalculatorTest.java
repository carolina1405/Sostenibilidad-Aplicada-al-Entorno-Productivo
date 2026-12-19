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

        List<ConsumptionRecord> reversed = List.of(
                new ConsumptionRecord(hour.plusSeconds(3600), new BigDecimal("1")),
                new ConsumptionRecord(hour, new BigDecimal("2")));
        InvoiceSummary orderedSummary = new InvoiceCalculator().calculate(
                reversed, prices, new BigDecimal("3.45"), new BigDecimal("0.078"),
                new BigDecimal("5.1127"), new BigDecimal("0.027"), new BigDecimal("21"));
        assertEquals(new BigDecimal("0.70"), orderedSummary.energyCost(), "coste con registros desordenados");

        assertRejected("lista vacía", () -> new InvoiceCalculator().calculate(
                List.of(), prices, new BigDecimal("3.45"), new BigDecimal("0.078"),
                new BigDecimal("5.1127"), new BigDecimal("0.027"), new BigDecimal("21")));
        assertRejected("precio horario ausente", () -> new InvoiceCalculator().calculate(
                consumption, Map.of(hour, new BigDecimal("0.20")), new BigDecimal("3.45"),
                new BigDecimal("0.078"), new BigDecimal("5.1127"),
                new BigDecimal("0.027"), new BigDecimal("21")));
        assertRejected("potencia negativa", () -> new InvoiceCalculator().calculate(
                consumption, prices, new BigDecimal("-1"), new BigDecimal("0.078"),
                new BigDecimal("5.1127"), new BigDecimal("0.027"), new BigDecimal("21")));
        assertRejected("IVA nulo", () -> new InvoiceCalculator().calculate(
                consumption, prices, new BigDecimal("3.45"), new BigDecimal("0.078"),
                new BigDecimal("5.1127"), new BigDecimal("0.027"), null));
        assertRejected("consumo negativo", () -> new InvoiceCalculator().calculate(
                List.of(new ConsumptionRecord(hour, new BigDecimal("-0.1"))),
                prices, new BigDecimal("3.45"), new BigDecimal("0.078"),
                new BigDecimal("5.1127"), new BigDecimal("0.027"), new BigDecimal("21")));
        assertRejected("fecha nula", () -> new InvoiceCalculator().calculate(
                List.of(new ConsumptionRecord(null, BigDecimal.ONE)),
                prices, new BigDecimal("3.45"), new BigDecimal("0.078"),
                new BigDecimal("5.1127"), new BigDecimal("0.027"), new BigDecimal("21")));

        Instant firstDay = Instant.parse("2026-08-02T08:00:00Z");
        Instant lastDay = Instant.parse("2026-08-05T08:00:00Z");
        InvoiceSummary withDayGap = new InvoiceCalculator().calculate(
                List.of(new ConsumptionRecord(firstDay, BigDecimal.ONE),
                        new ConsumptionRecord(lastDay, BigDecimal.ONE)),
                Map.of(firstDay, new BigDecimal("0.20"), lastDay, new BigDecimal("0.20")),
                new BigDecimal("3.45"), new BigDecimal("0.078"),
                new BigDecimal("5.1127"), new BigDecimal("0.027"), new BigDecimal("21"));
        assertEquals(4L, withDayGap.days(), "días naturales incluidos a través de un hueco");

        InvoiceSummary oneRecord = new InvoiceCalculator().calculate(
                List.of(new ConsumptionRecord(hour, BigDecimal.ONE)),
                Map.of(hour, new BigDecimal("0.20")), new BigDecimal("3.45"),
                new BigDecimal("0.078"), new BigDecimal("5.1127"),
                new BigDecimal("0.027"), new BigDecimal("21"));
        assertEquals(1L, oneRecord.days(), "día de un único registro");
        System.out.println("InvoiceCalculatorTest: OK");
    }

    private static void assertRejected(String label, Runnable calculation) {
        try {
            calculation.run();
            throw new AssertionError("se esperaba rechazar " + label);
        } catch (service.InvoiceCalculationException expected) {
            if (expected.getMessage().isBlank()) {
                throw new AssertionError("el rechazo de " + label + " debe tener contexto");
            }
        }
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

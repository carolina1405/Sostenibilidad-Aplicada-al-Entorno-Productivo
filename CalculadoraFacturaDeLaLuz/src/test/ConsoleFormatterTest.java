package test;

import console.ConsoleFormatter;
import model.BillingPeriod;
import model.HourlyRecord;
import model.InvoiceLineItem;
import model.InvoiceResult;
import model.RoundingPolicy;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

public class ConsoleFormatterTest {
    public static void main(String[] args) {
        Instant hour = Instant.parse("2026-08-10T08:00:00Z");
        InvoiceResult result = new InvoiceResult(
                BillingPeriod.forMonth(YearMonth.of(2026, 8), ZoneId.of("Europe/Madrid")),
                List.of(new HourlyRecord(hour, new BigDecimal("0.555"), new BigDecimal("0.20"))),
                new BigDecimal("0.555"),
                new BigDecimal("0.111"),
                new BigDecimal("0.11"),
                Optional.of(new BigDecimal("0.20000000")),
                new BigDecimal("0.08"),
                new BigDecimal("0.19"),
                new BigDecimal("0.01"),
                new BigDecimal("0.03"),
                new BigDecimal("0.29"),
                new BigDecimal("0.05"),
                List.of(),
                List.of(new InvoiceLineItem("ENERGY", "Término de energía",
                                new BigDecimal("0.111"), new BigDecimal("0.11")),
                        new InvoiceLineItem("VAT", "IVA",
                                new BigDecimal("0.05"), new BigDecimal("0.05"))),
                new BigDecimal("0.28"),
                744,
                1,
                List.of("Cobertura incompleta: faltan lecturas."),
                RoundingPolicy.UNROUNDED_TAX_BASES);

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        PrintStream originalOut = System.out;
        try {
            System.setOut(new PrintStream(output, true, StandardCharsets.UTF_8));
            new ConsoleFormatter().printResults(result);
        } finally {
            System.setOut(originalOut);
        }

        String report = output.toString(StandardCharsets.UTF_8);
        assertContains(report, "ESTIMACIÓN PVPC - NO VERIFICADA");
        assertContains(report, "Rango de lecturas");
        assertContains(report, "Cobertura horaria");
        assertContains(report, "1 / 744 h");
        assertContains(report, "AVISO: Cobertura incompleta");
        assertContains(report, "HORAS CON PVPC MÁS CARO");
        assertContains(report, "DESGLOSE ESTIMADO");
        assertContains(report, "Sin red. (€)");
        assertContains(report, "╔");
        assertContains(report, "TOTAL A PAGAR");
        System.out.println("ConsoleFormatterTest: OK");
    }

    private static void assertContains(String report, String expected) {
        if (!report.contains(expected)) {
            throw new AssertionError("el informe no contiene: " + expected);
        }
    }
}

package test;

import console.ConsoleFormatter;
import model.HourlyRecord;
import model.InvoiceSummary;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;

public class ConsoleFormatterTest {
    public static void main(String[] args) {
        Instant hour = Instant.parse("2026-08-10T08:00:00Z");
        InvoiceSummary summary = new InvoiceSummary(
                1,
                List.of(new HourlyRecord(hour, new BigDecimal("0.555"), new BigDecimal("0.20"))),
                new BigDecimal("0.555"),
                new BigDecimal("0.11"),
                new BigDecimal("0.20000000"),
                new BigDecimal("0.08"),
                new BigDecimal("0.01"),
                new BigDecimal("0.03"),
                new BigDecimal("0.05"),
                new BigDecimal("0.28"));

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        PrintStream originalOut = System.out;
        try {
            System.setOut(new PrintStream(output, true, StandardCharsets.UTF_8));
            new ConsoleFormatter().printResults(YearMonth.of(2026, 8), summary,
                    new BigDecimal("0.078"), new BigDecimal("5.1127"),
                    new BigDecimal("0.027"), new BigDecimal("21"));
        } finally {
            System.setOut(originalOut);
        }

        String report = output.toString(StandardCharsets.UTF_8);
        assertContains(report, "ESTIMACIÓN DE FACTURA PVPC");
        assertContains(report, "Rango registrado");
        assertContains(report, "HORAS CON PVPC MÁS CARO");
        assertContains(report, "DESGLOSE ESTIMADO");
        assertContains(report, "TOTAL A PAGAR");
        System.out.println("ConsoleFormatterTest: OK");
    }

    private static void assertContains(String report, String expected) {
        if (!report.contains(expected)) {
            throw new AssertionError("el informe no contiene: " + expected);
        }
    }
}

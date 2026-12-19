package console;

import model.HourlyRecord;
import model.InvoiceSummary;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.ZoneId;
import java.time.YearMonth;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.Locale;

public final class ConsoleFormatter {
    private static final ZoneId SPANISH_ZONE = ZoneId.of("Europe/Madrid");

    public void printResults(YearMonth month, InvoiceSummary summary,
                             BigDecimal powerPrice, BigDecimal electricityTaxPercent,
                             BigDecimal meterRentalPerDay, BigDecimal vatPercent) {
        ZonedDateTime firstHour = summary.hourlyRecords().get(0).timestamp().atZone(SPANISH_ZONE);
        ZonedDateTime lastHour = summary.hourlyRecords().get(summary.hourlyRecords().size() - 1)
                .timestamp().atZone(SPANISH_ZONE);

        System.out.println("\nResultados para " + month + " (" + summary.hourlyRecords().size() + " horas)");
        System.out.println("Cálculos a partir de: " + firstHour);
        System.out.println("Periodo: " + firstHour + " a " + lastHour
                + " (" + summary.days() + " día(s) de calendario)");
        System.out.println("Consumo total: " + format(summary.totalConsumption(), 3) + " kWh");
        System.out.println("Precio medio ponderado de energía: "
                + format(summary.weightedAverage(), 5) + " €/kWh");
        System.out.println("\nTres horas con el PVPC más caro:");
        summary.hourlyRecords().stream()
                .sorted(Comparator.comparing(HourlyRecord::price).reversed()).limit(3)
                .forEach(this::printHourlyRecord);
        System.out.println("\nTres horas con el PVPC más barato:");
        summary.hourlyRecords().stream()
                .sorted(Comparator.comparing(HourlyRecord::price)).limit(3)
                .forEach(this::printHourlyRecord);

        System.out.println("\nDesglose estimado de la factura");
        System.out.printf("%-58s %14s%n", "Concepto", "Importe");
        System.out.println("=".repeat(73));
        printBreakdownLine("Término de energía", summary.energyCost());
        printBreakdownLine("Término de potencia (" + formatCompact(powerPrice) + " €/kW/día)",
                summary.powerCost());
        printBreakdownLine("Impuesto eléctrico (" + formatCompact(electricityTaxPercent) + "%)",
                summary.electricityTax());
        printBreakdownLine("Alquiler del contador (" + formatCompact(meterRentalPerDay) + " €/día)",
                summary.meterRental());
        printBreakdownLine("IVA (" + formatCompact(vatPercent) + "%)", summary.vat());
        System.out.println("-".repeat(73));
        printBreakdownLine("TOTAL A PAGAR", summary.totalBill());
        System.out.println("Potencia estimada con un único periodo.");
        System.out.println("Cálculo estimado con los tipos indicados; no contempla otros conceptos, descuentos "
                + "ni cambios legales de impuestos.");
    }

    private void printBreakdownLine(String concept, BigDecimal amount) {
        System.out.printf("%-58s %14s%n", concept, euros(amount));
    }

    private void printHourlyRecord(HourlyRecord record) {
        System.out.println("  " + record.timestamp().atZone(SPANISH_ZONE)
                + " — " + format(record.price(), 5) + " €/kWh"
                + ", consumo " + format(record.consumption(), 3) + " kWh");
    }

    public static String format(BigDecimal value, int decimalPlaces) {
        return String.format(Locale.forLanguageTag("es-ES"), "%." + decimalPlaces + "f",
                value.setScale(decimalPlaces, RoundingMode.HALF_UP));
    }

    private static String formatCompact(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString().replace('.', ',');
    }

    private static String euros(BigDecimal value) {
        return format(value, 2) + " €";
    }
}

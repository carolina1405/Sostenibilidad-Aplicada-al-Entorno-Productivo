package console;

import model.HourlyRecord;
import model.InvoiceLineItem;
import model.InvoiceResult;
import model.InvoiceSummary;
import model.RoundingPolicy;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.ZoneId;
import java.time.YearMonth;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class ConsoleFormatter {
    private static final ZoneId SPANISH_ZONE = ZoneId.of("Europe/Madrid");
    private static final DateTimeFormatter HOUR_FORMAT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm xxx", Locale.forLanguageTag("es-ES"));
    private static final int LINE_WIDTH = 78;
    private static final int HEADER_CONTENT_WIDTH = LINE_WIDTH - 4;

    public void printResults(InvoiceResult result) {
        List<HourlyRecord> records = result.hourlyRecords();
        ZonedDateTime firstHour = records.get(0).timestamp().atZone(result.billingPeriod().zone());
        ZonedDateTime lastHour = records.get(records.size() - 1).timestamp()
                .atZone(result.billingPeriod().zone());

        System.out.println();
        printHeader(result.metadata().realVerified()
                ? "FACTURA PVPC - REAL VERIFICADO" : "ESTIMACIÓN PVPC - NO VERIFICADA");
        printMetadataLine("Modo", result.metadata().calculationMode().toUpperCase(Locale.ROOT));
        printMetadataLine("Mes consultado", YearMonth.from(result.billingPeriod().startDateInclusive()).toString());
        printMetadataLine("Tarifa / territorio",
                result.metadata().tariff() + " / " + result.metadata().territory());
        printMetadataLine("Reglas", result.metadata().rulesVersion() + " ("
                + (result.metadata().rulesVerified() ? "verificadas" : "NO verificadas") + ")");
        printMetadataLine("ESIOS", "indicador " + result.metadata().esiosIndicatorId()
                + " | geo_id " + result.metadata().esiosGeoId()
                + " | " + result.metadata().esiosZoneName());
        printMetadataLine("Rango consultado", result.metadata().esiosRangeStart()
                + " - " + result.metadata().esiosRangeEnd());
        for (String source : result.metadata().ruleSources()) {
            printWrapped(source, "  Fuente: ", "          ");
        }
        for (model.RuleSource source : result.metadata().structuredRuleSources()) {
            printWrapped(source.field() + " | " + source.type() + " | " + source.reference()
                    + " | " + source.url() + " | consulta " + source.consultedDate()
                    + " | " + source.note(), "  Fuente: ", "          ");
        }
        printMetadataLine("Periodo facturado", result.billingPeriod().startDateInclusive()
                + " a " + result.billingPeriod().endDateInclusive()
                + " (" + result.billingPeriod().billableDays() + " días)");
        printMetadataLine("Rango de lecturas", formatHour(firstHour) + " - " + formatHour(lastHour));
        printMetadataLine("Cobertura horaria", coverageBar(result));
        printWrapped("Las horas sin lectura no se imputan como consumo.", "  ", "  ");
        for (String warning : result.warnings()) {
            printWrapped(warning, "  ! AVISO: ", "            ");
        }

        printSection("RESUMEN DE CONSUMO");
        printSummaryLine("Consumo medido", format(result.totalConsumption(), 3) + " kWh");
        printSummaryLine("Precio medio ponderado", result.weightedAverage()
                .map(value -> format(value, 5) + " €/kWh")
                .orElse("N/D (sin consumo)"));
        printSummaryLine("Coste de energía", euros(result.energyCost()));

        printHourlyTable("HORAS CON PVPC MÁS CARO",
                records, Comparator.comparing(HourlyRecord::price).reversed());
        printHourlyTable("HORAS CON PVPC MÁS BARATO",
                records, Comparator.comparing(HourlyRecord::price));

        printSection("DESGLOSE ESTIMADO");
        System.out.printf("  %-46s %14s %14s%n", "Concepto", "Sin red. (€)", "Importe");
        printThinRule();
        BigDecimal rawTotal = BigDecimal.ZERO;
        for (InvoiceLineItem line : result.lines()) {
            printBreakdownLine(line.description(), line.rawAmount(), line.amount());
            rawTotal = rawTotal.add(line.rawAmount());
        }
        printThinRule();
        printBreakdownLine("TOTAL A PAGAR", rawTotal, result.totalBill());
        printMetadataLine("Base impuesto eléctrico", euros(result.electricityTaxBase()));
        printMetadataLine("Base " + result.metadata().indirectTaxName(), euros(result.vatBase()));
        printMetadataLine("Redondeo", "líneas a céntimos HALF_UP; bases fiscales "
                + (result.roundingPolicy() == RoundingPolicy.ROUNDED_TAX_BASES
                ? "redondeadas" : "sin redondear"));
        printWrapped("Estimación orientativa: no es factura ni liquidación fiscal. Pueden faltar "
                + "cargos, descuentos, bono social u otras condiciones del contrato.",
                "  Nota: ", "        ");
        printFooter();
    }

    public void printResults(YearMonth month, InvoiceSummary summary,
                             BigDecimal powerPrice, BigDecimal electricityTaxPercent,
                             BigDecimal meterRentalPerDay, BigDecimal vatPercent) {
        List<HourlyRecord> records = summary.hourlyRecords();
        ZonedDateTime firstHour = records.get(0).timestamp().atZone(SPANISH_ZONE);
        ZonedDateTime lastHour = records.get(records.size() - 1).timestamp().atZone(SPANISH_ZONE);

        System.out.println();
        printHeader("ESTIMACIÓN DE FACTURA PVPC");
        printMetadataLine("Mes seleccionado", month.toString());
        printMetadataLine("Rango registrado", formatHour(firstHour) + " - " + formatHour(lastHour));
        printMetadataLine("Horas registradas", Integer.toString(records.size()));
        printMetadataLine("Días para costes fijos",
                summary.days() + " (entre la primera y última fecha registrada)");
        printWrapped("Las horas omitidas no se imputan como consumo.", "  ", "  ");

        printSection("RESUMEN DE CONSUMO");
        printSummaryLine("Consumo medido", format(summary.totalConsumption(), 3) + " kWh");
        printSummaryLine("Precio medio ponderado", format(summary.weightedAverage(), 5) + " €/kWh");

        printHourlyTable("HORAS CON PVPC MÁS CARO",
                records, Comparator.comparing(HourlyRecord::price).reversed());
        printHourlyTable("HORAS CON PVPC MÁS BARATO",
                records, Comparator.comparing(HourlyRecord::price));

        printSection("DESGLOSE ESTIMADO");
        System.out.printf("  %-46s %14s %14s%n", "Concepto", "Sin red. (€)", "Importe");
        printThinRule();
        printBreakdownLine("Término de energía", summary.energyCost(), summary.energyCost());
        printBreakdownLine("Término de potencia (" + formatCompact(powerPrice) + " €/kW/día)",
                summary.powerCost(), summary.powerCost());
        printBreakdownLine("Impuesto eléctrico (" + formatCompact(electricityTaxPercent) + "%)",
                summary.electricityTax(), summary.electricityTax());
        printBreakdownLine("Alquiler del contador (" + formatCompact(meterRentalPerDay) + " €/día)",
                summary.meterRental(), summary.meterRental());
        printBreakdownLine("IVA (" + formatCompact(vatPercent) + "%)", summary.vat(), summary.vat());
        printThinRule();
        printBreakdownLine("TOTAL A PAGAR", summary.totalBill(), summary.totalBill());
        printWrapped("Importes por concepto redondeados a céntimos (HALF_UP). Estimación con "
                + "un único periodo de potencia; no incluye otros conceptos ni cambios legales.",
                "  Nota: ", "        ");
        printFooter();
    }

    private void printHourlyTable(String title, List<HourlyRecord> records,
                                  Comparator<HourlyRecord> comparator) {
        printSection(title);
        System.out.printf("  %-25s %15s %15s%n", "Fecha y hora", "PVPC (€/kWh)", "Consumo (kWh)");
        printThinRule();
        records.stream()
                .sorted(comparator)
                .limit(3)
                .forEach(record -> System.out.printf("  %-25s %15s %15s%n",
                        formatHour(record.timestamp().atZone(SPANISH_ZONE)),
                        format(record.price(), 5),
                        format(record.consumption(), 3)));
    }

    private void printSummaryLine(String label, String value) {
        System.out.printf("  %-53s %18s%n", label, value);
    }

    private void printBreakdownLine(String concept, BigDecimal rawAmount, BigDecimal amount) {
        System.out.printf("  %-46s %14s %14s%n", concept,
                format(rawAmount, 4), euros(amount));
    }

    private void printMetadataLine(String label, String value) {
        System.out.printf("  %-21s : %s%n", label, value);
    }

    private String coverageBar(InvoiceResult result) {
        long expected = result.expectedHourlyReadings();
        long registered = result.registeredHourlyReadings();
        int filled = expected == 0 ? 0 : BigDecimal.valueOf(registered)
                .multiply(BigDecimal.valueOf(20))
                .divide(BigDecimal.valueOf(expected), 0, RoundingMode.HALF_UP).intValue();
        filled = Math.min(20, filled);
        String percentage = expected == 0 ? "N/D"
                : format(BigDecimal.valueOf(registered).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(expected), 1, RoundingMode.HALF_UP), 1) + "%";
        return "[" + "#".repeat(filled) + "-".repeat(20 - filled) + "] "
                + registered + " / " + expected + " h (" + percentage + ")";
    }

    private void printWrapped(String text, String firstPrefix, String nextPrefix) {
        StringBuilder line = new StringBuilder(firstPrefix);
        for (String word : text.split("\\s+")) {
            if (line.length() > firstPrefix.length()
                    && line.length() + 1 + word.length() > LINE_WIDTH) {
                System.out.println(line);
                line = new StringBuilder(nextPrefix);
            }
            if (line.length() + word.length() > LINE_WIDTH && line.length() == nextPrefix.length()) {
                int available = LINE_WIDTH - line.length();
                line.append(word, 0, available);
                System.out.println(line);
                line = new StringBuilder(nextPrefix);
                word = word.substring(available);
                while (word.length() + line.length() > LINE_WIDTH) {
                    available = LINE_WIDTH - line.length();
                    line.append(word, 0, available);
                    System.out.println(line);
                    line = new StringBuilder(nextPrefix);
                    word = word.substring(available);
                }
            }
            if (line.length() > (line.toString().startsWith(firstPrefix)
                    ? firstPrefix.length() : nextPrefix.length())) {
                line.append(' ');
            }
            line.append(word);
        }
        if (line.length() > 0) {
            System.out.println(line);
        }
    }

    private void printHeader(String title) {
        System.out.println("╔" + "═".repeat(LINE_WIDTH - 2) + "╗");
        System.out.printf("║ %-" + HEADER_CONTENT_WIDTH + "s ║%n", title);
        System.out.println("╚" + "═".repeat(LINE_WIDTH - 2) + "╝");
    }

    private void printSection(String title) {
        System.out.println();
        int fill = Math.max(1, LINE_WIDTH - title.length() - 8);
        System.out.println("  ┌─ " + title + " " + "─".repeat(fill) + "┐");
    }

    private void printThinRule() {
        System.out.println("  " + "─".repeat(LINE_WIDTH - 2));
    }

    private void printFooter() {
        System.out.println("╚" + "═".repeat(LINE_WIDTH - 2) + "╝");
    }

    private String formatHour(ZonedDateTime hour) {
        return HOUR_FORMAT.format(hour);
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

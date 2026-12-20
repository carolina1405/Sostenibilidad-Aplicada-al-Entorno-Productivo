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

    public void printResults(InvoiceResult result) {
        List<HourlyRecord> records = result.hourlyRecords();
        ZonedDateTime firstHour = records.get(0).timestamp().atZone(result.billingPeriod().zone());
        ZonedDateTime lastHour = records.get(records.size() - 1).timestamp()
                .atZone(result.billingPeriod().zone());

        System.out.println();
        printRule('=');
        System.out.printf("  ESTIMACIÓN PVPC  |  MES SELECCIONADO: %s%n",
                YearMonth.from(result.billingPeriod().startDateInclusive()));
        printRule('=');
        System.out.printf("  Periodo facturado : %s a %s (%d días)%n",
                result.billingPeriod().startDateInclusive(),
                result.billingPeriod().endDateInclusive(),
                result.billingPeriod().billableDays());
        System.out.println("  Rango de lecturas : " + formatHour(firstHour) + " - " + formatHour(lastHour));
        System.out.printf("  Cobertura horaria : %d / %d horas%n",
                result.registeredHourlyReadings(), result.expectedHourlyReadings());
        System.out.println("  Las horas sin lectura no se imputan como consumo.");
        for (String warning : result.warnings()) {
            System.out.println("  AVISO: " + warning);
        }

        System.out.println();
        System.out.println("  RESUMEN DE CONSUMO");
        printRule('-');
        printSummaryLine("Consumo total", format(result.totalConsumption(), 3) + " kWh");
        printSummaryLine("Precio medio ponderado", result.weightedAverage()
                .map(value -> format(value, 5) + " €/kWh")
                .orElse("N/D (sin consumo)"));
        printSummaryLine("Coste de energía", euros(result.energyCost()));

        System.out.println();
        printHourlyTable("HORAS CON PVPC MÁS CARO",
                records, Comparator.comparing(HourlyRecord::price).reversed());
        System.out.println();
        printHourlyTable("HORAS CON PVPC MÁS BARATO",
                records, Comparator.comparing(HourlyRecord::price));

        System.out.println();
        System.out.println("  DESGLOSE ESTIMADO");
        printRule('=');
        System.out.printf("  %-53s %18s%n", "Concepto", "Importe");
        printRule('-');
        for (InvoiceLineItem line : result.lines()) {
            printBreakdownLine(line.description(), line.amount());
        }
        printRule('-');
        printBreakdownLine("TOTAL A PAGAR", result.totalBill());
        System.out.println("  Base impuesto eléctrico: " + euros(result.electricityTaxBase()));
        System.out.println("  Base IVA: " + euros(result.vatBase()));
        System.out.println("  Redondeo por concepto: céntimos HALF_UP; bases fiscales "
                + (result.roundingPolicy() == RoundingPolicy.ROUNDED_TAX_BASES
                ? "redondeadas." : "sin redondear."));
        System.out.println("  Estimación orientativa, no es factura ni liquidación fiscal.");
        System.out.println("  Verifique tipos y tratamiento fiscal vigentes; pueden faltar cargos,");
        System.out.println("  descuentos, bono social u otras condiciones del contrato.");
        printRule('=');
    }

    public void printResults(YearMonth month, InvoiceSummary summary,
                             BigDecimal powerPrice, BigDecimal electricityTaxPercent,
                             BigDecimal meterRentalPerDay, BigDecimal vatPercent) {
        List<HourlyRecord> records = summary.hourlyRecords();
        ZonedDateTime firstHour = records.get(0).timestamp().atZone(SPANISH_ZONE);
        ZonedDateTime lastHour = records.get(records.size() - 1).timestamp().atZone(SPANISH_ZONE);

        System.out.println();
        printRule('=');
        System.out.printf("  ESTIMACIÓN DE FACTURA PVPC  |  MES SELECCIONADO: %s%n", month);
        printRule('=');

        System.out.println("  Rango registrado : " + formatHour(firstHour) + " - " + formatHour(lastHour));
        System.out.printf("  Horas registradas: %d%n", records.size());
        System.out.printf("  Días para costes : %d (entre la primera y última fecha registrada)%n",
                summary.days());
        System.out.println("  Las horas omitidas no se imputan como consumo.");
        System.out.println();

        System.out.println("  RESUMEN DE CONSUMO");
        printRule('-');
        printSummaryLine("Consumo total", format(summary.totalConsumption(), 3) + " kWh");
        printSummaryLine("Precio medio ponderado", format(summary.weightedAverage(), 5) + " €/kWh");

        System.out.println();
        printHourlyTable("HORAS CON PVPC MÁS CARO",
                records, Comparator.comparing(HourlyRecord::price).reversed());
        System.out.println();
        printHourlyTable("HORAS CON PVPC MÁS BARATO",
                records, Comparator.comparing(HourlyRecord::price));

        System.out.println();
        System.out.println("  DESGLOSE ESTIMADO");
        printRule('=');
        System.out.printf("  %-53s %18s%n", "Concepto", "Importe");
        printRule('-');
        printBreakdownLine("Término de energía", summary.energyCost());
        printBreakdownLine("Término de potencia (" + formatCompact(powerPrice) + " €/kW/día)",
                summary.powerCost());
        printBreakdownLine("Impuesto eléctrico (" + formatCompact(electricityTaxPercent) + "%)",
                summary.electricityTax());
        printBreakdownLine("Alquiler del contador (" + formatCompact(meterRentalPerDay) + " €/día)",
                summary.meterRental());
        printBreakdownLine("IVA (" + formatCompact(vatPercent) + "%)", summary.vat());
        printRule('-');
        printBreakdownLine("TOTAL A PAGAR", summary.totalBill());
        System.out.println("  Importes por concepto redondeados a céntimos (HALF_UP).");
        System.out.println("  Estimación con un único periodo de potencia; no incluye otros conceptos,");
        System.out.println("  descuentos ni posibles cambios legales de impuestos o tarifas.");
        printRule('=');
    }

    private void printHourlyTable(String title, List<HourlyRecord> records,
                                  Comparator<HourlyRecord> comparator) {
        System.out.println("  " + title);
        printRule('-');
        System.out.printf("  %-25s %17s %17s%n", "Fecha y hora", "PVPC (€/kWh)", "Consumo (kWh)");
        records.stream()
                .sorted(comparator)
                .limit(3)
                .forEach(record -> System.out.printf("  %-25s %17s %17s%n",
                        formatHour(record.timestamp().atZone(SPANISH_ZONE)),
                        format(record.price(), 5),
                        format(record.consumption(), 3)));
    }

    private void printSummaryLine(String label, String value) {
        System.out.printf("  %-53s %18s%n", label, value);
    }

    private void printBreakdownLine(String concept, BigDecimal amount) {
        System.out.printf("  %-53s %18s%n", concept, euros(amount));
    }

    private String formatHour(ZonedDateTime hour) {
        return HOUR_FORMAT.format(hour);
    }

    private void printRule(char character) {
        System.out.println(String.valueOf(character).repeat(LINE_WIDTH));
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

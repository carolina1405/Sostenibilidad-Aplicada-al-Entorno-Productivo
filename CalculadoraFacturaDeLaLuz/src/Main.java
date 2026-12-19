/*
 * Calculadora mensual de la factura eléctrica: solicita mes, potencia contratada y un CSV
 * con fecha y consumo para cada hora. Descarga los precios PVPC de ESIOS y calcula la factura.
 */
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Scanner;

// Calculadora mensual que lee el consumo de un CSV y consulta los precios PVPC a ESIOS.
public class Main {
    // Zona horaria usada por la tarifa peninsular y valores predeterminados editables en consola.
    private static final ZoneId SPANISH_ZONE = ZoneId.of("Europe/Madrid");
    private static final BigDecimal DEFAULT_POWER_PRICE_PER_DAY = new BigDecimal("0.078");
    private static final BigDecimal DEFAULT_ELECTRICITY_TAX_PERCENT = new BigDecimal("5.1127");
    private static final BigDecimal DEFAULT_METER_RENTAL_PER_DAY = new BigDecimal("0.027");
    private static final BigDecimal DEFAULT_VAT_PERCENT = new BigDecimal("21");

    // Ejecuta el flujo principal y muestra errores de entrada o de conexión de forma legible.
    public static void main(String[] args) {
        try (Scanner scanner = new Scanner(System.in)) {
            runCalculator(scanner);
        } catch (IOException e) {
            System.err.println("No se pudo completar el cálculo: " + e.getMessage());
        } catch (IllegalArgumentException e) {
            System.err.println("Error en los datos: " + e.getMessage());
        }
    }

    // Solicita los datos generales, lee el CSV y calcula el importe de la factura.
    private static void runCalculator(Scanner scanner) throws IOException {
        System.out.println("Calculadora mensual de factura eléctrica PVPC");
        System.out.println("El consumo se lee del CSV y los precios PVPC se consultan en ESIOS.");
        System.out.println("Requiere Internet y la variable de entorno ESIOS_API_TOKEN.");
        System.out.println("Formato CSV: fecha-hora y consumo separados por punto y coma, coma o espacios.");
        System.out.println("Ejemplo: 2026-01-01T00:00:00+01:00;0,250");

        int year = readInteger(scanner, "Año del consumo: ", 1900, 9999);
        int monthNumber = readInteger(scanner, "Mes (1-12): ", 1, 12);
        YearMonth month = YearMonth.of(year, monthNumber);
        Path dataFile = readFilePath(scanner);
        BigDecimal contractedPower = readNonNegativeNumber(scanner, "Potencia contratada en kW: ");
        BigDecimal powerPrice = readNonNegativeNumber(scanner,
                "Precio de potencia en €/kW/día (por defecto 0,078): ",
                DEFAULT_POWER_PRICE_PER_DAY);
        BigDecimal electricityTaxPercent = readNonNegativeNumber(scanner,
                "Impuesto eléctrico en % (por defecto 5,1127): ",
                DEFAULT_ELECTRICITY_TAX_PERCENT);
        BigDecimal meterRentalPerDay = readNonNegativeNumber(scanner,
                "Alquiler del contador en €/día (por defecto 0,027): ",
                DEFAULT_METER_RENTAL_PER_DAY);
        BigDecimal vatPercent = readNonNegativeNumber(scanner,
                "IVA en % (por defecto 21): ",
                DEFAULT_VAT_PERCENT);

        List<ConsumptionRecord> consumptionRecords = readHourlyConsumption(dataFile, month);
        Instant periodStart = consumptionRecords.get(0).timestamp();
        Instant periodEnd = consumptionRecords.get(consumptionRecords.size() - 1).timestamp()
                .plusSeconds(3600);
        Map<Instant, BigDecimal> prices = EsiosPriceClient.fetchHourlyPrices(periodStart, periodEnd);
        List<HourlyRecord> records = new ArrayList<>(consumptionRecords.size());
        for (ConsumptionRecord record : consumptionRecords) {
            BigDecimal price = prices.get(record.timestamp());
            if (price == null) {
                throw new IllegalArgumentException("ESIOS no proporcionó un precio PVPC para "
                        + record.timestamp().atZone(SPANISH_ZONE) + ".");
            }
            records.add(new HourlyRecord(record.timestamp(), record.consumption(), price));
        }

        // BigDecimal evita errores binarios de coma flotante durante las sumas y multiplicaciones.
        BigDecimal totalConsumption = BigDecimal.ZERO;
        BigDecimal energyCost = BigDecimal.ZERO;
        for (HourlyRecord record : records) {
            totalConsumption = totalConsumption.add(record.consumption());
            energyCost = energyCost.add(record.consumption().multiply(record.price()));
        }

        long days = ChronoUnit.DAYS.between(
                periodStart.atZone(SPANISH_ZONE).toLocalDate(),
                periodEnd.minusSeconds(1).atZone(SPANISH_ZONE).toLocalDate()) + 1;
        // El impuesto eléctrico grava energía y potencia; el alquiler se añade antes del IVA.
        BigDecimal powerCost = contractedPower.multiply(powerPrice).multiply(BigDecimal.valueOf(days));
        BigDecimal electricityTax = energyCost.add(powerCost).multiply(electricityTaxPercent.movePointLeft(2));
        BigDecimal meterRental = meterRentalPerDay.multiply(BigDecimal.valueOf(days));
        BigDecimal vat = energyCost.add(powerCost).add(electricityTax).add(meterRental)
                .multiply(vatPercent.movePointLeft(2));
        BigDecimal totalBill = energyCost.add(powerCost).add(electricityTax).add(meterRental).add(vat);
        BigDecimal weightedAverage = totalConsumption.signum() == 0
                ? BigDecimal.ZERO : energyCost.divide(totalConsumption, 8, RoundingMode.HALF_UP);

        printResults(month, days, records, totalConsumption, energyCost, weightedAverage,
                powerCost, powerPrice, electricityTax, electricityTaxPercent,
                meterRental, meterRentalPerDay, vat, vatPercent, totalBill);
    }

    // Lee del CSV local la fecha y el consumo de cada hora.
    private static List<ConsumptionRecord> readHourlyConsumption(Path file, YearMonth month) throws IOException {
        Map<Instant, ConsumptionRecord> recordsByHour = new HashMap<>();
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        for (int lineNumber = 0; lineNumber < lines.size(); lineNumber++) {
            String line = lines.get(lineNumber).trim();
            if (line.isEmpty() || line.startsWith("#") || lineNumber == 0 && line.toLowerCase(Locale.ROOT)
                    .contains("fecha")) {
                continue;
            }
            String[] columns = parseColumns(line);
            if (columns.length != 2) {
                throw new IllegalArgumentException("línea " + (lineNumber + 1)
                        + " del CSV: se esperan fecha-hora y consumo separados por punto y coma, "
                        + "coma o espacios.");
            }
            Instant timestamp = parseInstant(columns[0].trim());
            ZonedDateTime localTimestamp = timestamp.atZone(SPANISH_ZONE);
            if (localTimestamp.getMinute() != 0 || localTimestamp.getSecond() != 0
                    || localTimestamp.getNano() != 0) {
                throw new IllegalArgumentException("la fecha-hora debe coincidir con el inicio de una hora "
                        + "(línea " + (lineNumber + 1) + ").");
            }
            BigDecimal consumption = parseDecimal(columns[1].trim(), "consumo en línea " + (lineNumber + 1));
            if (consumption.signum() < 0) {
                throw new IllegalArgumentException("el consumo no puede ser negativo (línea "
                        + (lineNumber + 1) + ").");
            }
            if (!isInMonth(timestamp, month)) {
                throw new IllegalArgumentException("la fecha " + columns[0]
                        + " no pertenece al mes seleccionado.");
            }
            if (recordsByHour.putIfAbsent(timestamp, new ConsumptionRecord(timestamp, consumption)) != null) {
                throw new IllegalArgumentException("fecha-hora duplicada en el CSV: " + columns[0]);
            }
        }
        List<ConsumptionRecord> records = new ArrayList<>(recordsByHour.values());
        records.sort(Comparator.comparing(ConsumptionRecord::timestamp));
        if (records.isEmpty()) {
            throw new IllegalArgumentException("el CSV no contiene registros de consumo.");
        }
        return records;
    }

    private static String[] parseColumns(String line) {
        int semicolon = line.indexOf(';');
        if (semicolon >= 0) {
            return line.split(";", -1);
        }

        int comma = line.indexOf(',');
        if (comma >= 0) {
            return new String[] {line.substring(0, comma), line.substring(comma + 1)};
        }

        return line.trim().split("\\s+", 2);
    }

    // Presenta el promedio ponderado, horas extremas y desglose final de impuestos y costes.
    private static void printResults(YearMonth month, long days, List<HourlyRecord> records,
                                     BigDecimal totalConsumption, BigDecimal energyCost,
                                     BigDecimal weightedAverage, BigDecimal powerCost,
                                     BigDecimal powerPrice, BigDecimal electricityTax,
                                     BigDecimal electricityTaxPercent, BigDecimal meterRental,
                                     BigDecimal meterRentalPerDay, BigDecimal vat,
                                     BigDecimal vatPercent, BigDecimal totalBill) {
        ZonedDateTime firstHour = records.get(0).timestamp().atZone(SPANISH_ZONE);
        ZonedDateTime lastHour = records.get(records.size() - 1).timestamp().atZone(SPANISH_ZONE);
        System.out.println("\nResultados para " + month + " (" + records.size() + " horas)");
        System.out.println("Cálculos a partir de: " + firstHour);
        System.out.println("Periodo: " + firstHour + " a " + lastHour
                + " (" + days + " día(s) de calendario)");
        System.out.println("Consumo total: " + format(totalConsumption, 3) + " kWh");
        System.out.println("Precio medio ponderado de energía: " + format(weightedAverage, 5) + " €/kWh");
        System.out.println("\nTres horas con el PVPC más caro:");
        records.stream().sorted(Comparator.comparing(HourlyRecord::price).reversed()).limit(3)
                .forEach(record -> printHourlyRecord(record));
        System.out.println("\nTres horas con el PVPC más barato:");
        records.stream().sorted(Comparator.comparing(HourlyRecord::price)).limit(3)
                .forEach(record -> printHourlyRecord(record));

        System.out.println("\nDesglose estimado de la factura");
        System.out.printf("%-58s %14s%n", "Concepto", "Importe");
        System.out.println("=".repeat(73));
        printBreakdownLine("Término de energía", energyCost);
        printBreakdownLine("Término de potencia (" + formatCompact(powerPrice) + " €/kW/día)",
                powerCost);
        printBreakdownLine("Impuesto eléctrico (" + formatCompact(electricityTaxPercent) + "%)",
                electricityTax);
        printBreakdownLine("Alquiler del contador (" + formatCompact(meterRentalPerDay) + " €/día)",
                meterRental);
        printBreakdownLine("IVA (" + formatCompact(vatPercent) + "%)", vat);
        System.out.println("-".repeat(73));
        printBreakdownLine("TOTAL A PAGAR", totalBill);
        System.out.println("Potencia estimada con un único periodo.");
        System.out.println("Cálculo estimado con los tipos indicados; no contempla otros conceptos, descuentos "
                + "ni cambios legales de impuestos.");
    }

    private static void printBreakdownLine(String concept, BigDecimal amount) {
        System.out.printf("%-58s %14s%n", concept, euros(amount));
    }

    // Imprime una hora con su fecha local, precio PVPC y consumo registrado.
    private static void printHourlyRecord(HourlyRecord record) {
        System.out.println("  " + record.timestamp().atZone(SPANISH_ZONE)
                + " — " + format(record.price(), 5) + " €/kWh"
                + ", consumo " + format(record.consumption(), 3) + " kWh");
    }

    // Valida que el archivo indicado exista antes de intentar leerlo.
    private static Path readFilePath(Scanner scanner) {
        System.out.print("Ruta del CSV de consumos horarios: ");
        String input = scanner.nextLine().trim();
        if (input.isEmpty()) {
            throw new IllegalArgumentException("debes indicar la ruta del CSV de consumos.");
        }
        Path file = Path.of(input);
        if (!Files.isRegularFile(file)) {
            throw new IllegalArgumentException("no se encuentra el archivo: " + file);
        }
        return file;
    }

    // Lee un entero dentro de los límites indicados, repitiendo la pregunta si es incorrecto.
    private static int readInteger(Scanner scanner, String prompt, int minimum, int maximum) {
        while (true) {
            System.out.print(prompt);
            try {
                int value = Integer.parseInt(scanner.nextLine().trim());
                if (value >= minimum && value <= maximum) {
                    return value;
                }
            } catch (NumberFormatException ignored) {
                // Se vuelve a solicitar el dato cuando no es un entero válido.
            }
            System.out.println("Introduce un entero entre " + minimum + " y " + maximum + ".");
        }
    }

    // Sobrecarga sin valor predeterminado para los datos numéricos obligatorios.
    private static BigDecimal readNonNegativeNumber(Scanner scanner, String prompt) {
        return readNonNegativeNumber(scanner, prompt, null);
    }

    // Lee un decimal no negativo y permite utilizar un valor predeterminado al pulsar Intro.
    private static BigDecimal readNonNegativeNumber(Scanner scanner, String prompt, BigDecimal defaultValue) {
        while (true) {
            System.out.print(prompt);
            String input = scanner.nextLine().trim().replace(',', '.');
            if (input.isEmpty() && defaultValue != null) {
                return defaultValue;
            }
            try {
                BigDecimal value = new BigDecimal(input);
                if (value.signum() >= 0) {
                    return value;
                }
            } catch (NumberFormatException ignored) {
                // Se vuelve a solicitar el dato cuando no es un número válido.
            }
            System.out.println("Introduce un número igual o mayor que cero.");
        }
    }

    // Convierte el consumo del CSV y proporciona un mensaje claro si el formato no es numérico.
    private static BigDecimal parseDecimal(String text, String description) {
        try {
            return new BigDecimal(text.replace(',', '.'));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("valor no válido para " + description + ": " + text);
        }
    }

    // Convierte una fecha ISO-8601 a Instant para comparar horas incluso en cambios de horario.
    private static Instant parseInstant(String text) {
        try {
            return Instant.parse(text);
        } catch (DateTimeParseException ignored) {
            try {
                return ZonedDateTime.parse(text).toInstant();
            } catch (DateTimeParseException e) {
                throw new IllegalArgumentException("fecha-hora ISO-8601 no válida: " + text);
            }
        }
    }

    // Verifica que una hora UTC caiga dentro del mes local seleccionado.
    private static boolean isInMonth(Instant timestamp, YearMonth month) {
        Instant start = month.atDay(1).atStartOfDay(SPANISH_ZONE).toInstant();
        Instant end = month.plusMonths(1).atDay(1).atStartOfDay(SPANISH_ZONE).toInstant();
        return !timestamp.isBefore(start) && timestamp.isBefore(end);
    }

    // Formatea cantidades con separador decimal español y redondeo HALF_UP para su presentación.
    private static String format(BigDecimal value, int decimalPlaces) {
        return String.format(Locale.forLanguageTag("es-ES"), "%." + decimalPlaces + "f",
                value.setScale(decimalPlaces, RoundingMode.HALF_UP));
    }

    private static String formatCompact(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString().replace('.', ',');
    }

    // Añade el símbolo de euros al importe redondeado a céntimos.
    private static String euros(BigDecimal value) {
        return format(value, 2) + " €";
    }

    // Registro horario ya emparejado con consumo y precio expresados en kWh y €/kWh.
    private record HourlyRecord(Instant timestamp, BigDecimal consumption, BigDecimal price) {
    }

    private record ConsumptionRecord(Instant timestamp, BigDecimal consumption) {
    }
}

import client.EsiosPriceClient;
import client.EsiosPriceService;
import client.EsiosConfigurationException;
import client.EsiosApiException;
import console.ConsoleFormatter;
import model.ConsumptionRecord;
import model.InvoiceSummary;
import parser.CsvConsumptionParser;
import parser.CsvFileException;
import parser.CsvValidationException;
import service.InvoiceCalculator;
import service.InvoiceCalculationException;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Scanner;

public class Main {
    private static final BigDecimal DEFAULT_POWER_PRICE_PER_DAY = new BigDecimal("0.078");
    private static final BigDecimal DEFAULT_ELECTRICITY_TAX_PERCENT = new BigDecimal("5.1127");
    private static final BigDecimal DEFAULT_METER_RENTAL_PER_DAY = new BigDecimal("0.027");
    private static final BigDecimal DEFAULT_VAT_PERCENT = new BigDecimal("21");

    public static void main(String[] args) {
        try (Scanner scanner = new Scanner(System.in)) {
            runCalculator(scanner, new EsiosPriceClient());
        } catch (EsiosConfigurationException e) {
            System.err.println("Error de configuración ESIOS: " + e.getMessage());
        } catch (EsiosApiException e) {
            System.err.println("Error de comunicación con ESIOS: " + e.getMessage());
        } catch (CsvFileException e) {
            System.err.println("Error al leer el CSV: " + e.getMessage());
        } catch (CsvValidationException e) {
            System.err.println("Error en el CSV: " + e.getMessage());
        } catch (InvoiceCalculationException e) {
            System.err.println("Error en el cálculo: " + e.getMessage());
        } catch (IOException e) {
            System.err.println("Error de entrada/salida no esperado: " + e.getMessage());
        }
    }

    static void runCalculator(Scanner scanner, EsiosPriceService priceService) throws IOException {
        System.out.println();
        System.out.println("==============================================================");
        System.out.println("       CALCULADORA DE FACTURA ELÉCTRICA PVPC");
        System.out.println("==============================================================");
        System.out.println("  Consumo horario desde CSV | Precios regulados de ESIOS");
        System.out.println("  Requiere conexión a Internet y ESIOS_API_TOKEN.");
        System.out.println("  CSV: fecha-hora y consumo separados por ;, coma o espacios.");
        System.out.println("  Ejemplo: 2026-01-01T00:00:00+01:00;0,250");
        System.out.println("--------------------------------------------------------------");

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

        List<ConsumptionRecord> consumptionRecords =
                new CsvConsumptionParser().parse(dataFile, month);
        if (consumptionRecords.isEmpty()) {
            throw new CsvValidationException("el CSV no contiene registros de consumo.");
        }
        Instant periodStart = consumptionRecords.get(0).timestamp();
        Instant periodEnd = consumptionRecords.get(consumptionRecords.size() - 1).timestamp()
                .plusSeconds(3600);
        Map<Instant, BigDecimal> prices = priceService.fetchHourlyPrices(periodStart, periodEnd);

        InvoiceSummary summary = new InvoiceCalculator().calculate(
                consumptionRecords, prices, contractedPower, powerPrice,
                electricityTaxPercent, meterRentalPerDay, vatPercent);
        new ConsoleFormatter().printResults(month, summary, powerPrice,
                electricityTaxPercent, meterRentalPerDay, vatPercent);
    }

    private static Path readFilePath(Scanner scanner) {
        System.out.print("Ruta del CSV de consumos horarios: ");
        String input = scanner.nextLine().trim();
        if (input.isEmpty()) {
            throw new CsvValidationException("debes indicar la ruta del CSV de consumos.");
        }
        Path file = CsvConsumptionParser.resolveCsvPath(input);
        if (!Files.isRegularFile(file)) {
            throw new CsvValidationException("no se encuentra el archivo CSV: " + file);
        }
        return file;
    }

    private static int readInteger(Scanner scanner, String prompt, int minimum, int maximum) {
        while (true) {
            System.out.print(prompt);
            try {
                int value = Integer.parseInt(scanner.nextLine().trim());
                if (value >= minimum && value <= maximum) {
                    return value;
                }
            } catch (NumberFormatException ignored) {
                // Vuelve a solicitar el dato cuando no es un entero válido.
            }
            System.out.println("Introduce un entero entre " + minimum + " y " + maximum + ".");
        }
    }

    private static BigDecimal readNonNegativeNumber(Scanner scanner, String prompt) {
        return readNonNegativeNumber(scanner, prompt, null);
    }

    private static BigDecimal readNonNegativeNumber(Scanner scanner, String prompt,
                                                     BigDecimal defaultValue) {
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
                // Vuelve a solicitar el dato cuando no es un número válido.
            }
            System.out.println("Introduce un número igual o mayor que cero.");
        }
    }
}

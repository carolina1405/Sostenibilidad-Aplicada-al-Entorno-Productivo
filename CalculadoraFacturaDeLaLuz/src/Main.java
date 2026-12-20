import client.EsiosPriceClient;
import client.EsiosPriceService;
import client.EsiosConfigurationException;
import client.EsiosApiException;
import console.ConsoleFormatter;
import model.AdditionalCharge;
import model.BillingPeriod;
import model.ConsumptionRecord;
import model.CoveragePolicy;
import model.InvoiceRequest;
import model.InvoiceResult;
import model.PowerPeriod;
import model.PowerTariff;
import model.RoundingPolicy;
import model.TaxRegime;
import model.TaxTreatment;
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
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
        System.out.println("Periodo a calcular: 1) fechas cubiertas por el CSV  2) mes completo");
        int periodMode = readInteger(scanner, "Selecciona 1 o 2: ", 1, 2);
        System.out.println("Configuración: 1) simple (un periodo)  2) avanzada");
        int configurationMode = readInteger(scanner, "Selecciona 1 o 2: ", 1, 2);
        Path dataFile = readFilePath(scanner);
        PowerTariff powerTariff = configurationMode == 1
                ? readSinglePeriodPowerTariff(scanner)
                : readMultiPeriodPowerTariff(scanner);
        BigDecimal electricityTaxPercent = readNonNegativeNumber(scanner,
                "Impuesto eléctrico en % (por defecto 5,1127): ",
                DEFAULT_ELECTRICITY_TAX_PERCENT);
        BigDecimal meterRentalPerDay = readNonNegativeNumber(scanner,
                "Alquiler del contador en €/día (por defecto 0,027): ",
                DEFAULT_METER_RENTAL_PER_DAY);
        BigDecimal vatPercent = readNonNegativeNumber(scanner,
                "IVA en % (por defecto 21): ",
                DEFAULT_VAT_PERCENT);

        Optional<BigDecimal> minimumElectricityTaxPerMWh = Optional.empty();
        TaxTreatment energyTreatment = TaxTreatment.electricityAndVat();
        TaxTreatment powerTreatment = TaxTreatment.electricityAndVat();
        TaxTreatment meterTreatment = TaxTreatment.vatOnly();
        boolean electricityTaxSubjectToVat = true;
        List<AdditionalCharge> additionalCharges = new ArrayList<>();
        CoveragePolicy coveragePolicy = CoveragePolicy.REPORT_INCOMPLETE;
        RoundingPolicy roundingPolicy = RoundingPolicy.ROUNDED_TAX_BASES;

        if (configurationMode == 2) {
            if (readYesNo(scanner, "¿Configurar mínimo del impuesto eléctrico? (s/n, por defecto n): ", false)) {
                BigDecimal minimum = readNonNegativeNumber(scanner,
                        "Mínimo aplicable en €/MWh (a todo el consumo elegible): ");
                minimumElectricityTaxPerMWh = Optional.of(minimum);
            }
            energyTreatment = readTaxTreatment(scanner, "energía", energyTreatment);
            powerTreatment = readTaxTreatment(scanner, "potencia", powerTreatment);
            meterTreatment = readTaxTreatment(scanner, "alquiler del contador", meterTreatment);
            electricityTaxSubjectToVat = readYesNo(scanner,
                    "¿El impuesto eléctrico forma parte de la base del IVA? (s/n, por defecto s): ", true);
            additionalCharges = readAdditionalCharges(scanner);

            System.out.println("Cobertura incompleta: 1) avisar y calcular  2) rechazar");
            coveragePolicy = readInteger(scanner, "Selecciona 1 o 2: ", 1, 2) == 1
                    ? CoveragePolicy.REPORT_INCOMPLETE : CoveragePolicy.REQUIRE_COMPLETE;
            System.out.println("Redondeo de bases fiscales: 1) sin redondear  2) a céntimos");
            roundingPolicy = readInteger(scanner, "Selecciona 1 o 2: ", 1, 2) == 1
                    ? RoundingPolicy.UNROUNDED_TAX_BASES : RoundingPolicy.ROUNDED_TAX_BASES;
        }

        List<ConsumptionRecord> consumptionRecords =
                new CsvConsumptionParser().parse(dataFile, month);
        if (consumptionRecords.isEmpty()) {
            throw new CsvValidationException("el CSV no contiene registros de consumo.");
        }
        BillingPeriod billingPeriod = periodMode == 1
                ? BillingPeriod.observed(consumptionRecords, java.time.ZoneId.of("Europe/Madrid"))
                : BillingPeriod.forMonth(month, java.time.ZoneId.of("Europe/Madrid"));
        Instant periodStart = consumptionRecords.get(0).timestamp();
        Instant periodEnd = consumptionRecords.get(consumptionRecords.size() - 1).timestamp()
                .plusSeconds(3600);
        Map<Instant, BigDecimal> prices = priceService.fetchHourlyPrices(periodStart, periodEnd);

        InvoiceRequest request = new InvoiceRequest(
                billingPeriod,
                consumptionRecords,
                prices,
                powerTariff,
                meterRentalPerDay,
                meterTreatment,
                new TaxRegime(electricityTaxPercent, vatPercent,
                        minimumElectricityTaxPerMWh, electricityTaxSubjectToVat,
                        energyTreatment, powerTreatment),
                additionalCharges,
                coveragePolicy,
                roundingPolicy);
        InvoiceResult result = new InvoiceCalculator().calculate(request);
        new ConsoleFormatter().printResults(result);
    }

    private static PowerTariff readSinglePeriodPowerTariff(Scanner scanner) {
        BigDecimal contractedPower = readNonNegativeNumber(scanner, "Potencia contratada en kW: ");
        BigDecimal powerPrice = readNonNegativeNumber(scanner,
                "Precio de potencia en €/kW/día (por defecto 0,078): ",
                DEFAULT_POWER_PRICE_PER_DAY);
        return PowerTariff.singlePeriod(contractedPower, powerPrice);
    }

    private static PowerTariff readMultiPeriodPowerTariff(Scanner scanner) {
        Map<PowerPeriod, BigDecimal> powers = new EnumMap<>(PowerPeriod.class);
        Map<PowerPeriod, BigDecimal> rates = new EnumMap<>(PowerPeriod.class);
        for (PowerPeriod period : List.of(PowerPeriod.P1, PowerPeriod.P2, PowerPeriod.P3)) {
            if (readYesNo(scanner, "¿Configurar potencia " + period + "? (s/n, por defecto n): ", false)) {
                powers.put(period, readNonNegativeNumber(scanner,
                        "Potencia contratada " + period + " en kW: "));
                rates.put(period, readNonNegativeNumber(scanner,
                        "Precio de potencia " + period + " en €/kW/día (por defecto 0,078): ",
                        DEFAULT_POWER_PRICE_PER_DAY));
            }
        }
        if (powers.isEmpty()) {
            throw new InvoiceCalculationException("debes configurar al menos un tramo de potencia.");
        }
        return new PowerTariff(powers, rates);
    }

    private static TaxTreatment readTaxTreatment(Scanner scanner, String concept,
                                                TaxTreatment defaults) {
        boolean electricityTaxable = readYesNo(scanner,
                "¿" + concept + " sujeto al impuesto eléctrico? (s/n, por defecto "
                        + (defaults.electricityTaxable() ? "s" : "n") + "): ",
                defaults.electricityTaxable());
        boolean vatTaxable = readYesNo(scanner,
                "¿" + concept + " sujeto al IVA? (s/n, por defecto "
                        + (defaults.vatTaxable() ? "s" : "n") + "): ",
                defaults.vatTaxable());
        return new TaxTreatment(electricityTaxable, vatTaxable);
    }

    private static List<AdditionalCharge> readAdditionalCharges(Scanner scanner) {
        List<AdditionalCharge> charges = new ArrayList<>();
        while (readYesNo(scanner, "¿Añadir un cargo o descuento adicional? (s/n, por defecto n): ", false)) {
            String description;
            do {
                System.out.print("Descripción del cargo: ");
                description = scanner.nextLine().trim();
                if (description.isEmpty()) {
                    System.out.println("La descripción no puede estar vacía.");
                }
            } while (description.isEmpty());

            BigDecimal amount = readSignedNumber(scanner,
                    "Importe total del cargo (negativo para descuento) en €: ");
            TaxTreatment treatment = readTaxTreatment(scanner, description, TaxTreatment.none());
            charges.add(new AdditionalCharge("ADDITIONAL_" + (charges.size() + 1),
                    description, amount, treatment));
        }
        return charges;
    }

    private static boolean readYesNo(Scanner scanner, String prompt, boolean defaultValue) {
        while (true) {
            System.out.print(prompt);
            String input = scanner.nextLine().trim().toLowerCase(java.util.Locale.ROOT);
            if (input.isEmpty()) {
                return defaultValue;
            }
            if (input.equals("s") || input.equals("si") || input.equals("sí")) {
                return true;
            }
            if (input.equals("n") || input.equals("no")) {
                return false;
            }
            System.out.println("Responde s o n.");
        }
    }

    private static BigDecimal readSignedNumber(Scanner scanner, String prompt) {
        while (true) {
            System.out.print(prompt);
            String input = scanner.nextLine().trim().replace(',', '.');
            try {
                return new BigDecimal(input);
            } catch (NumberFormatException ignored) {
                System.out.println("Introduce un importe numérico.");
            }
        }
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

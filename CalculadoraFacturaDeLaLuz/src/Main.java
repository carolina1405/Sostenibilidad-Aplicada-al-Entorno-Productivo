import audit.InvoiceAuditExporter;
import client.EsiosApiException;
import client.EsiosConfigurationException;
import client.EsiosPriceClient;
import client.EsiosPriceService;
import config.RuleCatalog;
import config.RuleConfigurationException;
import console.ConsoleFormatter;
import model.AdditionalCharge;
import model.BillingPeriod;
import model.ConsumptionRecord;
import model.CoveragePolicy;
import model.InvoiceMetadata;
import model.InvoiceRequest;
import model.InvoiceResult;
import model.MinimumTaxApplicability;
import model.PowerPeriod;
import model.PowerTariff;
import model.RegulatoryRule;
import model.RoundingPolicy;
import model.TaxRegime;
import model.TaxTreatment;
import parser.CsvConsumptionParser;
import parser.CsvFileException;
import parser.CsvValidationException;
import service.InvoiceCalculationException;
import service.InvoiceCalculator;

import java.io.IOException;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.DateTimeException;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.Scanner;

public class Main {
    private static final int MINIMUM_JAVA_FEATURE = 21;
    private static final ZoneId SPANISH_ZONE = ZoneId.of("Europe/Madrid");
    private static final String DEFAULT_TERRITORY = "PENINSULA";
    private static final String DEFAULT_TARIFF = "2.0TD";
    private static final int INPUT_FIELD_WIDTH = 78;
    private static final Set<String> CLI_FLAGS = Set.of(
            "confirm-unverified-rules",
            "confirm-iee-minimum-applicability");
    private static final Set<String> CLI_OPTIONS = Set.of(
            "mode", "file", "rules", "year", "month", "start-date", "end-date",
            "period-mode", "territory", "tariff", "power-p1", "power-p2", "power-p3",
            "rate-p1", "rate-p2", "rate-p3", "power-single", "rate-single", "iee", "vat",
            "meter", "iee-minimum-eur-mwh", "coverage", "rounding", "esios-indicator-id",
            "esios-geo-id", "esios-zone", "audit-json", "audit-csv",
            "confirm-unverified-rules", "confirm-iee-minimum-applicability");

    public static void main(String[] args) {
        if (Runtime.version().feature() < MINIMUM_JAVA_FEATURE) {
            System.err.println("Se requiere Java 21 o posterior. Java detectado: "
                    + System.getProperty("java.version") + ".");
            System.exit(1);
            return;
        }
        configureUtf8Console();
        try {
            if (args.length > 0) {
                if (args.length == 1 && args[0].equals("--help")) {
                    printUsage();
                    return;
                }

                runNonInteractive(args, new EsiosPriceClient());
            } else {
                try (Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
                    runCalculator(scanner, new EsiosPriceClient());
                }
            }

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
        } catch (RuleConfigurationException e) {
            System.err.println("Error en las reglas regulatorias: " + e.getMessage());
        } catch (IOException e) {
            System.err.println("Error de entrada/salida: " + e.getMessage());
        }
    }

    private static void configureUtf8Console() {
        System.setOut(new PrintStream(new FileOutputStream(FileDescriptor.out),
                true, StandardCharsets.UTF_8));
        System.setErr(new PrintStream(new FileOutputStream(FileDescriptor.err),
                true, StandardCharsets.UTF_8));
    }

    static void runCalculator(Scanner scanner, EsiosPriceService priceService) throws IOException {
        printBanner();
        printInputSection("MODO DE CÁLCULO");
        System.out.println("1) Real: requiere reglas y fuentes verificadas");
        System.out.println("2) Estimación: permite reglas de ejemplo no verificadas");
        String calculationMode = readInteger(scanner, "Selecciona 1 o 2: ", 1, 2) == 1
                ? "real" : "estimate";
        RuleCatalog catalog;
        if (calculationMode.equals("real")) {
            catalog = RuleCatalog.loadDefault();
            if (catalog.isEmpty()) {
                System.out.println("El catálogo real no contiene reglas verificadas para calcular.");
                if (readYesNo(scanner,
                        "¿Continuar como estimación con reglas no verificadas? (s/n): ", false)) {
                    calculationMode = "estimate";
                    catalog = RuleCatalog.loadExamples();
                } else {
                    printInputSectionEnd();
                    throw new RuleConfigurationException(
                            "cálculo real bloqueado: no hay reglas verificadas disponibles.");
                }
            }
        } else {
            catalog = RuleCatalog.loadExamples();
        }
        printInputSectionEnd();

        printInputSection("PERIODO Y DATOS DEL CSV");
        int year = readInteger(scanner, "Año del consumo: ", 1900, 9999);
        int monthNumber = readInteger(scanner, "Mes (1-12): ", 1, 12);
        YearMonth month = YearMonth.of(year, monthNumber);
        System.out.println("Mes del CSV y de las reglas: " + month);
        String territory = readTerritory(scanner, catalog, month.atDay(1), DEFAULT_TARIFF);
        RegulatoryRule rule = catalog.select(month.atDay(1), territory, DEFAULT_TARIFF);
        if (!rule.covers(month.atEndOfMonth())) {
            throw new RuleConfigurationException("el mes seleccionado atraviesa un cambio de vigencia "
                    + "de reglas; divídelo en periodos separados.");
        }
        if (calculationMode.equals("real")) {
            requireRealReady(rule);
        } else {
            confirmRule(scanner, rule);
        }
        int esiosGeoId = rule.esiosGeoId();
        String esiosZoneName = rule.zoneName();
        if (esiosGeoId == 0) {
            printInputSection("ZONA DE PRECIOS ESIOS");
            System.out.println("La regla ilustrativa no inventa el geoId de la zona.");
            esiosGeoId = readInteger(scanner, "GeoId ESIOS de " + territoryLabel(territory) + ": ",
                    1, Integer.MAX_VALUE);
            esiosZoneName = territoryLabel(territory) + " (geoId " + esiosGeoId
                    + ", introducido por el usuario)";
            printInputSectionEnd();
        }

        System.out.println("Periodo a calcular: 1) fechas cubiertas por el CSV  2) mes completo");
        int periodMode = readInteger(scanner, "Selecciona 1 o 2: ", 1, 2);
        System.out.println("Configuración: 1) 2.0TD estándar (P1/P2)  "
                + "2) personalizada (potencia, impuestos y extras)");
        int configurationMode = readInteger(scanner, "Selecciona 1 o 2: ", 1, 2);
        if (calculationMode.equals("real") && configurationMode == 2) {
            throw new RuleConfigurationException("el modo real no admite cambios fiscales manuales; "
                    + "deben estar definidos y documentados en la regla verificada.");
        }
        Path dataFile = readFilePath(scanner);
        List<ConsumptionRecord> readings = new CsvConsumptionParser().parse(dataFile, month);
        BillingPeriod billingPeriod = periodMode == 1
                ? BillingPeriod.observed(readings, SPANISH_ZONE)
                : BillingPeriod.forMonth(month, SPANISH_ZONE);
        printInputSectionEnd();

        printInputSection("POTENCIA CONTRATADA");
        PowerTariff powerTariff = configurationMode == 1
                ? readTwoPeriodPowerTariff(scanner, rule)
                : readMultiPeriodPowerTariff(scanner, rule);
        if (calculationMode.equals("real") && !powerRatesMatch(powerTariff, rule)) {
            throw new RuleConfigurationException("el modo real no permite sobrescribir tarifas "
                    + "de potencia verificadas.");
        }
        printInputSectionEnd();

        printInputSection("IMPUESTOS Y CONTADOR");
        BigDecimal electricityTaxPercent = readNonNegativeNumber(scanner,
                "Impuesto eléctrico en % (regla " + rule.electricityTaxPercent() + "): ",
                rule.electricityTaxPercent());
        BigDecimal meterRentalPerDay = readNonNegativeNumber(scanner,
                "Alquiler del contador en €/día (regla " + rule.meterRentalPerDay() + "): ",
                rule.meterRentalPerDay());
        BigDecimal vatPercent = readNonNegativeNumber(scanner,
                rule.indirectTaxName() + " en % (regla " + rule.vatPercent() + "): ",
                rule.vatPercent());
        if (calculationMode.equals("real")
                && (electricityTaxPercent.compareTo(rule.electricityTaxPercent()) != 0
                || meterRentalPerDay.compareTo(rule.meterRentalPerDay()) != 0
                || vatPercent.compareTo(rule.vatPercent()) != 0)) {
            throw new RuleConfigurationException("el modo real no permite sobrescribir tipos ni "
                    + "alquiler definidos por la regla verificada.");
        }
        printInputSectionEnd();

        Optional<BigDecimal> minimumIee = Optional.empty();
        boolean minimumIeeEligibilityConfirmed = false;
        TaxTreatment energyTreatment = rule.energyTaxTreatment();
        TaxTreatment powerTreatment = rule.powerTaxTreatment();
        TaxTreatment meterTreatment = rule.meterTaxTreatment();
        boolean electricityTaxSubjectToVat = rule.electricityTaxSubjectToIndirectTax();
        List<AdditionalCharge> additionalCharges = new ArrayList<>();
        CoveragePolicy coveragePolicy = CoveragePolicy.REPORT_INCOMPLETE;
        RoundingPolicy roundingPolicy = RoundingPolicy.ROUNDED_TAX_BASES;

        if (configurationMode == 1 && calculationMode.equals("real")
                && rule.minimumTaxApplicability() == MinimumTaxApplicability.CONDITIONAL) {
            if (!readYesNo(scanner, "¿Confirmas que aplica el mínimo IEE? (s/n): ", false)) {
                throw new RuleConfigurationException("el cálculo real requiere confirmar "
                        + "la aplicabilidad condicional del mínimo IEE.");
            }
            minimumIee = rule.minimumElectricityTaxPerMWh();
            minimumIeeEligibilityConfirmed = true;
        }

        if (configurationMode == 2) {
            printInputSection("AJUSTES FISCALES");
            if (rule.minimumTaxApplicability() == MinimumTaxApplicability.NOT_APPLICABLE) {
                System.out.println("La regla indica que el mínimo IEE no aplica.");
            } else if (readYesNo(scanner,
                    "¿Confirmas que el mínimo IEE aplica a este suministro y periodo? (s/n): ", false)) {
                minimumIee = rule.minimumElectricityTaxPerMWh().isPresent()
                        ? rule.minimumElectricityTaxPerMWh()
                        : Optional.of(readNonNegativeNumber(scanner,
                        "Mínimo aplicable en €/MWh: "));
                minimumIeeEligibilityConfirmed = true;
            }
            if (calculationMode.equals("real")
                    && rule.minimumTaxApplicability() == MinimumTaxApplicability.CONDITIONAL
                    && !minimumIeeEligibilityConfirmed) {
                throw new RuleConfigurationException("el cálculo real requiere confirmar la "
                        + "aplicabilidad condicional del mínimo IEE.");
            }
            energyTreatment = readTaxTreatment(scanner, "energía", energyTreatment);
            powerTreatment = readTaxTreatment(scanner, "potencia", powerTreatment);
            meterTreatment = readTaxTreatment(scanner, "alquiler del contador", meterTreatment);
            electricityTaxSubjectToVat = readYesNo(scanner,
                    "¿El impuesto eléctrico forma parte de la base del IVA? (s/n, por defecto s): ", true);
            printInputSectionEnd();

            printInputSection("CARGOS Y DESCUENTOS");
            additionalCharges = readAdditionalCharges(scanner);
            printInputSectionEnd();

            printInputSection("COBERTURA Y REDONDEO");
            System.out.println("Cobertura incompleta: 1) avisar y calcular  2) rechazar");
            coveragePolicy = readInteger(scanner, "Selecciona 1 o 2: ", 1, 2) == 1
                    ? CoveragePolicy.REPORT_INCOMPLETE : CoveragePolicy.REQUIRE_COMPLETE;
            System.out.println("Redondeo de bases fiscales: 1) sin redondear  2) a céntimos");
            roundingPolicy = readInteger(scanner, "Selecciona 1 o 2: ", 1, 2) == 1
                    ? RoundingPolicy.UNROUNDED_TAX_BASES : RoundingPolicy.ROUNDED_TAX_BASES;
            printInputSectionEnd();
        }

        Map<String, String> inputs = inputSnapshot(dataFile, powerTariff, electricityTaxPercent,
                meterRentalPerDay, vatPercent, minimumIee);
        inputs.put("indirectTaxName", rule.indirectTaxName());
        inputs.put("minimumIeeApplicability", rule.minimumTaxApplicability().name());
        inputs.put("minimumIeeCondition", rule.minimumTaxCondition());
        inputs.put("periodMode", periodMode == 1 ? "observed" : "month");
        inputs.put("energyTaxTreatment", energyTreatment.toString());
        inputs.put("powerTaxTreatment", powerTreatment.toString());
        inputs.put("meterTaxTreatment", meterTreatment.toString());
        inputs.put("electricityTaxSubjectToVat", Boolean.toString(electricityTaxSubjectToVat));
        inputs.put("minimumIeeEligibilityConfirmed",
                Boolean.toString(minimumIeeEligibilityConfirmed));
        inputs.put("esiosGeoId", Integer.toString(esiosGeoId));
        inputs.put("esiosZoneName", esiosZoneName);
        inputs.put("coveragePolicy", coveragePolicy.name());
        inputs.put("roundingPolicy", roundingPolicy.name());
        for (int i = 0; i < additionalCharges.size(); i++) {
            inputs.put("additionalCharge." + (i + 1), additionalCharges.get(i).toString());
        }
        InvoiceResult result = calculate(priceService, rule, territory, DEFAULT_TARIFF, billingPeriod,
                readings, powerTariff, electricityTaxPercent, meterRentalPerDay, vatPercent,
                minimumIee, energyTreatment, powerTreatment, meterTreatment,
                electricityTaxSubjectToVat, additionalCharges, coveragePolicy, roundingPolicy, inputs,
                calculationMode, rule.esiosIndicatorId(), esiosGeoId, esiosZoneName);
        new ConsoleFormatter().printResults(result);
        writeOptionalAudits(scanner, result);
    }

    static void runNonInteractive(String[] args, EsiosPriceService priceService) throws IOException {
        Map<String, String> options = parseOptions(args);
        String calculationMode = options.getOrDefault("mode", "real").toLowerCase(Locale.ROOT);
        if (!calculationMode.equals("real") && !calculationMode.equals("estimate")) {
            throw new CsvValidationException("--mode debe ser real o estimate.");
        }
        Path defaultRulesPath = calculationMode.equals("real")
                ? RuleCatalog.DEFAULT_PATH : RuleCatalog.EXAMPLE_PATH;
        Path rulesPath = Path.of(options.getOrDefault("rules", defaultRulesPath.toString()));
        RuleCatalog catalog = RuleCatalog.load(rulesPath);
        String territory = options.getOrDefault("territory", DEFAULT_TERRITORY);
        String tariff = options.getOrDefault("tariff", DEFAULT_TARIFF);
        LocalDate startDate;
        LocalDate endDate;
        boolean usesExplicitDates = options.containsKey("start-date") || options.containsKey("end-date");
        if (usesExplicitDates) {
            if (!options.containsKey("start-date") || !options.containsKey("end-date")) {
                throw new CsvValidationException("--start-date y --end-date deben indicarse juntos.");
            }
            startDate = parseDate(options.get("start-date"), "--start-date");
            endDate = parseDate(options.get("end-date"), "--end-date");
            if (endDate.isBefore(startDate)) {
                throw new CsvValidationException("--end-date no puede ser anterior a --start-date.");
            }
        } else {
            if (!options.containsKey("year") || !options.containsKey("month")) {
                throw new CsvValidationException("indica --start-date/--end-date o --year/--month.");
            }
            YearMonth month = parseMonth(options.get("year"), options.get("month"));
            startDate = month.atDay(1);
            endDate = month.atEndOfMonth();
        }
        RegulatoryRule rule = catalog.select(startDate, territory, tariff);
        if (!rule.covers(endDate)) {
            throw new RuleConfigurationException("el periodo facturado atraviesa un cambio de vigencia "
                    + "de reglas; divídelo en periodos separados.");
        }
        if (calculationMode.equals("real")) {
            requireRealReady(rule);
        } else if (!rule.verified() && !options.containsKey("confirm-unverified-rules")) {
            throw new RuleConfigurationException("las reglas " + rule.version()
                    + " no están verificadas; añade --confirm-unverified-rules solo si aceptas "
                    + "un cálculo ilustrativo.");
        }

        ZoneId zone = SPANISH_ZONE;
        BillingPeriod requestedPeriod = new BillingPeriod(startDate, endDate.plusDays(1), zone);
        Path csv = CsvConsumptionParser.resolveCsvPath(required(options, "file"));
        if (!Files.isRegularFile(csv)) {
            throw new CsvValidationException("no se encuentra el archivo CSV: " + csv);
        }
        List<ConsumptionRecord> readings = new CsvConsumptionParser().parse(
                csv, requestedPeriod.startInclusive(), requestedPeriod.endExclusive());
        String periodMode = options.getOrDefault("period-mode", "month");
        BillingPeriod billingPeriod = switch (periodMode.toLowerCase(Locale.ROOT)) {
            case "month", "exact" -> requestedPeriod;
            case "observed" -> BillingPeriod.observed(readings, zone);
            default -> throw new CsvValidationException(
                    "--period-mode debe ser month, exact u observed.");
        };
        PowerTariff powerTariff = cliPowerTariff(options, rule);
        BigDecimal iee = cliDecimal(options, "iee", rule.electricityTaxPercent());
        BigDecimal meter = cliDecimal(options, "meter", rule.meterRentalPerDay());
        BigDecimal vat = cliDecimal(options, "vat", rule.vatPercent());
        boolean minimumConfirmed = options.containsKey("confirm-iee-minimum-applicability");
        boolean hasManualMinimum = options.containsKey("iee-minimum-eur-mwh");
        Optional<BigDecimal> minimumIee = Optional.empty();
        boolean minimumIeeEligibilityConfirmed = false;
        if (rule.minimumTaxApplicability() == MinimumTaxApplicability.NOT_APPLICABLE) {
            if (hasManualMinimum || minimumConfirmed) {
                throw new RuleConfigurationException("la regla indica que el mínimo IEE no aplica "
                        + "y no puede configurarse manualmente.");
            }
        } else if (hasManualMinimum || (calculationMode.equals("real")
                && rule.minimumTaxApplicability() == MinimumTaxApplicability.CONDITIONAL)) {
            if (!minimumConfirmed) {
                throw new RuleConfigurationException("confirma la aplicabilidad del mínimo IEE "
                        + "con --confirm-iee-minimum-applicability.");
            }
            minimumIee = hasManualMinimum
                    ? Optional.of(cliDecimal(options, "iee-minimum-eur-mwh", BigDecimal.ZERO))
                    : rule.minimumElectricityTaxPerMWh();
            if (minimumIee.isEmpty()) {
                throw new RuleConfigurationException("la regla condicional no proporciona el "
                        + "mínimo IEE; indica --iee-minimum-eur-mwh.");
            }
            minimumIeeEligibilityConfirmed = true;
        } else if (minimumConfirmed) {
            throw new RuleConfigurationException("la regla no determina la aplicabilidad del mínimo; "
                    + "indica también --iee-minimum-eur-mwh.");
        }
        CoveragePolicy coverage = switch (options.getOrDefault("coverage", "report").toLowerCase(Locale.ROOT)) {
            case "report" -> CoveragePolicy.REPORT_INCOMPLETE;
            case "strict" -> CoveragePolicy.REQUIRE_COMPLETE;
            default -> throw new CsvValidationException("--coverage debe ser report o strict.");
        };
        RoundingPolicy rounding = switch (options.getOrDefault("rounding", "rounded").toLowerCase(Locale.ROOT)) {
            case "rounded" -> RoundingPolicy.ROUNDED_TAX_BASES;
            case "unrounded" -> RoundingPolicy.UNROUNDED_TAX_BASES;
            default -> throw new CsvValidationException("--rounding debe ser rounded o unrounded.");
        };
        int indicatorId = cliPositiveInt(options, "esios-indicator-id", rule.esiosIndicatorId());
        if (rule.esiosGeoId() == 0 && !options.containsKey("esios-geo-id")) {
            throw new RuleConfigurationException("la regla ilustrativa no tiene un geoId ESIOS "
                    + "verificado; indica --esios-geo-id con la zona correspondiente.");
        }
        int geoId = cliPositiveInt(options, "esios-geo-id", rule.esiosGeoId());
        String defaultZoneName = rule.esiosGeoId() == 0
                ? territoryLabel(territory) + " (geoId " + geoId + ", introducido por el usuario)"
                : rule.zoneName();
        String zoneName = options.getOrDefault("esios-zone", defaultZoneName);
        if (calculationMode.equals("real")
                && (!powerRatesMatch(powerTariff, rule)
                || iee.compareTo(rule.electricityTaxPercent()) != 0
                || meter.compareTo(rule.meterRentalPerDay()) != 0
                || vat.compareTo(rule.vatPercent()) != 0
                || indicatorId != rule.esiosIndicatorId() || geoId != rule.esiosGeoId()
                || !zoneName.equals(rule.zoneName()))) {
            throw new RuleConfigurationException("el modo real no admite sobrescribir tarifas, "
                    + "impuestos, alquiler o parámetros ESIOS definidos por la regla.");
        }
        TaxTreatment energyTreatment = rule.energyTaxTreatment();
        TaxTreatment powerTreatment = rule.powerTaxTreatment();
        TaxTreatment meterTreatment = rule.meterTaxTreatment();
        boolean electricityTaxSubjectToIndirectTax = rule.electricityTaxSubjectToIndirectTax();
        Map<String, String> inputs = inputSnapshot(csv, powerTariff, iee, meter, vat, minimumIee);
        inputs.put("indirectTaxName", rule.indirectTaxName());
        inputs.put("minimumIeeApplicability", rule.minimumTaxApplicability().name());
        inputs.put("minimumIeeCondition", rule.minimumTaxCondition());
        inputs.put("esiosGeoId", Integer.toString(geoId));
        inputs.put("esiosZoneName", zoneName);
        inputs.put("periodMode", periodMode);
        inputs.put("coveragePolicy", coverage.name());
        inputs.put("roundingPolicy", rounding.name());
        inputs.put("energyTaxTreatment", energyTreatment.toString());
        inputs.put("powerTaxTreatment", powerTreatment.toString());
        inputs.put("meterTaxTreatment", meterTreatment.toString());
        inputs.put("electricityTaxSubjectToIndirectTax",
                Boolean.toString(electricityTaxSubjectToIndirectTax));
        inputs.put("minimumIeeEligibilityConfirmed",
                Boolean.toString(minimumIeeEligibilityConfirmed));

        InvoiceResult result = calculate(priceService, rule, territory, tariff, billingPeriod,
                readings, powerTariff, iee, meter, vat, minimumIee,
                energyTreatment, powerTreatment, meterTreatment,
                electricityTaxSubjectToIndirectTax, List.of(), coverage, rounding,
                inputs, calculationMode, indicatorId, geoId, zoneName);
        new ConsoleFormatter().printResults(result);
        InvoiceAuditExporter exporter = new InvoiceAuditExporter();
        if (options.containsKey("audit-json")) {
            exporter.writeJson(result,
                    resolveAuditPath(options.get("audit-json"), "auditoria-factura.json"));
        }
        if (options.containsKey("audit-csv")) {
            exporter.writeCsv(result,
                    resolveAuditPath(options.get("audit-csv"), "auditoria-factura.csv"));
        }
    }

    private static InvoiceResult calculate(
            EsiosPriceService priceService,
            RegulatoryRule rule,
            String territory,
            String tariff,
            BillingPeriod billingPeriod,
            List<ConsumptionRecord> readings,
            PowerTariff powerTariff,
            BigDecimal iee,
            BigDecimal meter,
            BigDecimal vat,
            Optional<BigDecimal> minimumIee,
            TaxTreatment energyTreatment,
            TaxTreatment powerTreatment,
            TaxTreatment meterTreatment,
            boolean electricityTaxSubjectToVat,
            List<AdditionalCharge> additionalCharges,
            CoveragePolicy coverage,
            RoundingPolicy rounding,
            Map<String, String> inputs,
            String calculationMode) throws IOException {
        return calculate(priceService, rule, territory, tariff, billingPeriod, readings, powerTariff,
                iee, meter, vat, minimumIee, energyTreatment, powerTreatment, meterTreatment,
                electricityTaxSubjectToVat, additionalCharges, coverage, rounding, inputs,
                calculationMode, rule.esiosIndicatorId(), rule.esiosGeoId(), rule.zoneName());
    }

    private static InvoiceResult calculate(
            EsiosPriceService priceService,
            RegulatoryRule rule,
            String territory,
            String tariff,
            BillingPeriod billingPeriod,
            List<ConsumptionRecord> readings,
            PowerTariff powerTariff,
            BigDecimal iee,
            BigDecimal meter,
            BigDecimal vat,
            Optional<BigDecimal> minimumIee,
            TaxTreatment energyTreatment,
            TaxTreatment powerTreatment,
            TaxTreatment meterTreatment,
            boolean electricityTaxSubjectToVat,
            List<AdditionalCharge> additionalCharges,
            CoveragePolicy coverage,
            RoundingPolicy rounding,
            Map<String, String> inputs,
            String calculationMode,
            int indicatorId,
            int geoId,
            String zoneName) throws IOException {
        Instant priceRangeStart = readings.stream().map(ConsumptionRecord::timestamp)
                .min(Instant::compareTo).orElseThrow().truncatedTo(java.time.temporal.ChronoUnit.HOURS);
        Instant priceRangeEnd = readings.stream().map(ConsumptionRecord::timestamp)
                .max(Instant::compareTo).orElseThrow().truncatedTo(java.time.temporal.ChronoUnit.HOURS)
                .plusSeconds(3600);
        Map<Instant, BigDecimal> prices = priceService.fetchHourlyPrices(
                priceRangeStart, priceRangeEnd, indicatorId, geoId);
        InvoiceMetadata metadata = new InvoiceMetadata(rule.version(), rule.sources(),
                rule.verified(), territory, tariff, indicatorId, geoId, zoneName,
                priceRangeStart, priceRangeEnd, inputs, calculationMode,
                rule.structuredSources(), rule.indirectTaxName(),
                rule.minimumTaxApplicability().name(), rule.minimumTaxCondition());
        InvoiceRequest request = new InvoiceRequest(billingPeriod, readings, prices, powerTariff,
                meter, meterTreatment,
                new TaxRegime(iee, vat, minimumIee, electricityTaxSubjectToVat,
                        energyTreatment, powerTreatment),
                additionalCharges, coverage, rounding, metadata);
        return new InvoiceCalculator().calculate(request);
    }

    private static PowerTariff readTwoPeriodPowerTariff(Scanner scanner, RegulatoryRule rule) {
        BigDecimal p1 = readNonNegativeNumber(scanner, "Potencia contratada P1 (kW): ");
        BigDecimal p2 = readNonNegativeNumber(scanner, "Potencia contratada P2 (kW): ");
        BigDecimal p1Rate = readNonNegativeNumber(scanner,
                "Precio potencia P1 €/kW/día (regla " + rule.powerRatesPerKwDay().get(PowerPeriod.P1) + "): ",
                rule.powerRatesPerKwDay().get(PowerPeriod.P1));
        BigDecimal p2Rate = readNonNegativeNumber(scanner,
                "Precio potencia P2 €/kW/día (regla " + rule.powerRatesPerKwDay().get(PowerPeriod.P2) + "): ",
                rule.powerRatesPerKwDay().get(PowerPeriod.P2));
        return new PowerTariff(
                Map.of(PowerPeriod.P1, p1, PowerPeriod.P2, p2),
                Map.of(PowerPeriod.P1, p1Rate, PowerPeriod.P2, p2Rate));
    }

    private static PowerTariff readMultiPeriodPowerTariff(Scanner scanner, RegulatoryRule rule) {
        Map<PowerPeriod, BigDecimal> powers = new EnumMap<>(PowerPeriod.class);
        Map<PowerPeriod, BigDecimal> rates = new EnumMap<>(PowerPeriod.class);
        for (PowerPeriod period : List.of(PowerPeriod.P1, PowerPeriod.P2, PowerPeriod.P3)) {
            if (readYesNo(scanner, "¿Configurar potencia " + period + "? (s/n, por defecto "
                    + (period != PowerPeriod.P3 ? "s" : "n") + "): ", period != PowerPeriod.P3)) {
                powers.put(period, readNonNegativeNumber(scanner,
                        "Potencia contratada " + period + " en kW: "));
                BigDecimal defaultRate = rule.powerRatesPerKwDay().get(period);
                rates.put(period, readNonNegativeNumber(scanner,
                        "Precio de potencia " + period + " en €/kW/día"
                                + (defaultRate == null ? ": " : " (regla " + defaultRate + "): "),
                        defaultRate));
            }
        }
        if (powers.isEmpty()) {
            throw new InvoiceCalculationException("debes configurar al menos un tramo de potencia.");
        }
        return new PowerTariff(powers, rates);
    }

    private static PowerTariff cliPowerTariff(Map<String, String> options, RegulatoryRule rule) {
        if (options.containsKey("power-single")) {
            BigDecimal rate = requiredDecimal(options, "rate-single");
            return PowerTariff.singlePeriod(cliDecimal(options, "power-single", null), rate);
        }
        if (!options.containsKey("power-p1") || !options.containsKey("power-p2")) {
            throw new CsvValidationException("el modo 2.0TD requiere --power-p1 y --power-p2.");
        }
        Map<PowerPeriod, BigDecimal> powers = new EnumMap<>(PowerPeriod.class);
        Map<PowerPeriod, BigDecimal> rates = new EnumMap<>(PowerPeriod.class);
        powers.put(PowerPeriod.P1, cliDecimal(options, "power-p1", null));
        powers.put(PowerPeriod.P2, cliDecimal(options, "power-p2", null));
        rates.put(PowerPeriod.P1,
                cliDecimal(options, "rate-p1", rule.powerRatesPerKwDay().get(PowerPeriod.P1)));
        rates.put(PowerPeriod.P2,
                cliDecimal(options, "rate-p2", rule.powerRatesPerKwDay().get(PowerPeriod.P2)));
        if (options.containsKey("power-p3")) {
            if (!options.containsKey("rate-p3")) {
                throw new CsvValidationException("--power-p3 requiere --rate-p3.");
            }
            powers.put(PowerPeriod.P3, cliDecimal(options, "power-p3", null));
            rates.put(PowerPeriod.P3, cliDecimal(options, "rate-p3", null));
        }
        return new PowerTariff(powers, rates);
    }

    private static void confirmRule(Scanner scanner, RegulatoryRule rule) {
        if (!rule.verified()) {
            System.out.println("AVISO: " + rule.version()
                    + " contiene valores ilustrativos, no validados como tarifas oficiales vigentes.");
            for (String source : rule.sources()) {
                System.out.println("  Fuente/nota: " + source);
            }
            if (!readYesNo(scanner, "¿Continuar con esta estimación no verificada? (s/n): ", false)) {
                throw new RuleConfigurationException("cálculo cancelado: reglas no verificadas.");
            }
        }
    }

    private static void requireRealReady(RegulatoryRule rule) {
        if (!rule.realReady()) {
            throw new RuleConfigurationException("cálculo real bloqueado: la regla "
                    + rule.version() + " no tiene verificación completa ni fuentes oficiales "
                    + "estructuradas para todos los campos.");
        }
    }

    private static boolean powerRatesMatch(PowerTariff tariff, RegulatoryRule rule) {
        return tariff.eurPerKwDay().entrySet().stream().allMatch(entry -> {
            BigDecimal verifiedRate = rule.powerRatesPerKwDay().get(entry.getKey());
            return verifiedRate != null && verifiedRate.compareTo(entry.getValue()) == 0;
        });
    }

    private static String readTerritory(Scanner scanner, RuleCatalog catalog,
                                        LocalDate date, String tariff) {
        List<String> availableTerritories = catalog.availableTerritories(date, tariff);
        if (availableTerritories.isEmpty()) {
            throw new RuleConfigurationException("no hay reglas para " + tariff + " el " + date
                    + " en el modo seleccionado.");
        }
        System.out.println("Territorios con reglas disponibles para " + tariff + " en " + date + ":");
        for (int index = 0; index < availableTerritories.size(); index++) {
            System.out.println((index + 1) + ") " + territoryLabel(availableTerritories.get(index)));
        }
        String prompt = availableTerritories.size() == 1
                ? "Selecciona 1: "
                : "Selecciona una opción (1-" + availableTerritories.size() + "): ";
        int selection = readInteger(scanner, prompt, 1, availableTerritories.size());
        return availableTerritories.get(selection - 1);
    }

    private static String territoryLabel(String territory) {
        return switch (territory.toUpperCase(Locale.ROOT)) {
            case "PENINSULA" -> "Península";
            case "BALEARES" -> "Baleares";
            case "CANARY_ISLANDS" -> "Canarias";
            case "CEUTA" -> "Ceuta";
            case "MELILLA" -> "Melilla";
            case "CEUTA_MELILLA" -> "Ceuta/Melilla";
            default -> territory;
        };
    }

    private static Map<String, String> inputSnapshot(Path file, PowerTariff power,
                                                      BigDecimal iee, BigDecimal meter,
                                                      BigDecimal vat,
                                                      Optional<BigDecimal> minimum) {
        Map<String, String> inputs = new LinkedHashMap<>();
        inputs.put("consumptionFile", file.getFileName().toString());
        inputs.put("powerKw", power.contractedKw().toString());
        inputs.put("powerRatesEurPerKwDay", power.eurPerKwDay().toString());
        inputs.put("ieePercent", iee.toPlainString());
        inputs.put("meterRentalPerDay", meter.toPlainString());
        inputs.put("vatPercent", vat.toPlainString());
        inputs.put("minimumIeeEurPerMWh", minimum.map(BigDecimal::toPlainString).orElse("not applied"));
        return inputs;
    }

    private static void writeOptionalAudits(Scanner scanner, InvoiceResult result) throws IOException {
        printInputSection("EXPORTAR INFORME DE AUDITORÍA");
        System.out.println("Cada respuesta vacía omite solo ese formato; para omitir ambos, deja ambas rutas vacías.");
        System.out.println("Indica solo el directorio, no el nombre del archivo. Si ya existe, se añade (1), (2), etc.");
        printPrompt("Directorio para guardar el informe JSON (Intro omite solo JSON): ");
        if (!scanner.hasNextLine()) {
            printInputSectionEnd();
            return;
        }
        String json = scanner.nextLine().trim();
        System.out.println();
        if (!json.isEmpty()) {
            Path destination = new InvoiceAuditExporter().writeJson(
                    result, resolveAuditPath(json, "auditoria-factura.json"));
            System.out.println("Informe JSON guardado en: " + destination.toAbsolutePath());
        }
        printPrompt("Directorio para guardar el informe CSV (Intro omite solo CSV): ");
        if (!scanner.hasNextLine()) {
            printInputSectionEnd();
            return;
        }
        String csv = scanner.nextLine().trim();
        System.out.println();
        if (!csv.isEmpty()) {
            Path destination = new InvoiceAuditExporter().writeCsv(
                    result, resolveAuditPath(csv, "auditoria-factura.csv"));
            System.out.println("Informe CSV guardado en: " + destination.toAbsolutePath());
        }
        printInputSectionEnd();
    }

    private static Path resolveAuditPath(String input, String defaultFileName) {
        return Path.of(input).resolve(defaultFileName);
    }

    private static Map<String, String> parseOptions(String[] args) {
        Map<String, String> options = new LinkedHashMap<>();
        for (int i = 0; i < args.length; i++) {
            if (!args[i].startsWith("--")) {
                throw new CsvValidationException("argumento no reconocido: " + args[i]);
            }
            String name = args[i].substring(2);
            if (options.containsKey(name)) {
                throw new CsvValidationException("opción repetida: --" + name);
            }
            if (CLI_FLAGS.contains(name)) {
                options.put(name, "true");
            } else {
                if (i + 1 >= args.length || args[i + 1].startsWith("--")) {
                    throw new CsvValidationException("falta un valor para --" + name + ".");
                }
                options.put(name, args[++i]);
            }
        }
        for (String name : options.keySet()) {
            if (!CLI_OPTIONS.contains(name)) {
                throw new CsvValidationException("opción no reconocida: --" + name);
            }
        }
        return options;
    }

    private static String required(Map<String, String> options, String key) {
        String value = options.get(key);
        if (value == null || value.isBlank()) {
            throw new CsvValidationException("falta la opción obligatoria --" + key + ".");
        }
        return value;
    }

    private static BigDecimal requiredDecimal(Map<String, String> options, String key) {
        if (!options.containsKey(key)) {
            throw new CsvValidationException("falta la opción obligatoria --" + key + ".");
        }
        return cliDecimal(options, key, null);
    }

    private static BigDecimal cliDecimal(Map<String, String> options, String key,
                                         BigDecimal defaultValue) {
        String value = options.get(key);
        if (value == null && defaultValue != null) {
            return defaultValue;
        }
        if (value == null) {
            throw new CsvValidationException("falta la opción --" + key + ".");
        }
        try {
            BigDecimal parsed = new BigDecimal(value.replace(',', '.'));
            if (parsed.signum() < 0) {
                throw new CsvValidationException("--" + key + " no puede ser negativo.");
            }
            return parsed;
        } catch (NumberFormatException e) {
            throw new CsvValidationException("--" + key + " debe ser un número válido.", e);
        }
    }

    private static int cliPositiveInt(Map<String, String> options, String key, int defaultValue) {
        if (!options.containsKey(key)) {
            return defaultValue;
        }
        try {
            int value = Integer.parseInt(options.get(key));
            if (value <= 0) {
                throw new CsvValidationException("--" + key + " debe ser un entero positivo.");
            }
            return value;
        } catch (NumberFormatException e) {
            throw new CsvValidationException("--" + key + " debe ser un entero positivo.", e);
        }
    }

    private static LocalDate parseDate(String value, String optionName) {
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new CsvValidationException(optionName + " debe tener formato ISO yyyy-MM-dd.", e);
        }
    }

    private static YearMonth parseMonth(String yearText, String monthText) {
        try {
            return YearMonth.of(Integer.parseInt(yearText), Integer.parseInt(monthText));
        } catch (NumberFormatException | DateTimeException e) {
            throw new CsvValidationException("--year y --month deben definir un mes válido.", e);
        }
    }

    private static void printBanner() {
        System.out.println();
        System.out.println("╔" + "═".repeat(60) + "╗");
        System.out.printf("║ %-58s ║%n", "ESTIMADOR DE FACTURA ELÉCTRICA PVPC");
        System.out.println("╠" + "═".repeat(60) + "╣");
        System.out.printf("║ %-58s ║%n", "CSV horario  |  PVPC ESIOS  |  potencia 2.0TD P1/P2");
        System.out.printf("║ %-58s ║%n", "Requiere ESIOS_API_TOKEN y conexión a Internet.");
        System.out.printf("║ %-58s ║%n", "No se extrapola el consumo de horas sin lectura.");
        System.out.println("╚" + "═".repeat(60) + "╝");
    }

    private static void printUsage() {
        System.out.println("Uso no interactivo:");
        System.out.println("java -cp out Main --mode real|estimate --file <csv> "
                + "--year <aaaa> --month <1-12>");
        System.out.println("  o --file <csv> --start-date <aaaa-mm-dd> --end-date <aaaa-mm-dd>");
        System.out.println("  --power-p1 <kW> --power-p2 <kW> [--rate-p1 <EUR/kW/día> --rate-p2 <...>]");
        System.out.println("  Alternativa de un periodo: --power-single <kW> --rate-single <EUR/kW/día>");
        System.out.println("  [--territory PENINSULA] [--tariff 2.0TD] [--rules <properties>]");
        System.out.println("  --mode real usa solo reglas verificadas; estimate requiere confirmar reglas de ejemplo.");
        System.out.println("  [--period-mode month|exact|observed] [--iee <pct>] [--vat <pct>] [--meter <EUR/día>]");
        System.out.println("  [--iee-minimum-eur-mwh <EUR/MWh>] [--coverage report|strict]");
        System.out.println("  Si se indica un mínimo manual, añade --confirm-iee-minimum-applicability.");
        System.out.println("  [--rounding rounded|unrounded] [--esios-indicator-id <id>]");
        System.out.println("  [--esios-geo-id <id>] [--esios-zone <nombre>]");
        System.out.println("  [--audit-json <directorio>] [--audit-csv <directorio>]");
        System.out.println("  Indica solo directorios; se usan nombres predeterminados y se añade (1), (2), etc. si existen.");
        System.out.println("  [--confirm-unverified-rules]");
        System.out.println("  El token ESIOS se configura exclusivamente con ESIOS_API_TOKEN.");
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
                description = readInputLine(scanner, "Descripción del cargo: ").trim();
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
            String input = readInputLine(scanner, prompt).trim().toLowerCase(Locale.ROOT);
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
            String input = readInputLine(scanner, prompt).trim().replace(',', '.');
            try {
                return new BigDecimal(input);
            } catch (NumberFormatException ignored) {
                System.out.println("Introduce un importe numérico.");
            }
        }
    }

    private static Path readFilePath(Scanner scanner) {
        String input = readInputLine(scanner, "Ruta del CSV de consumos horarios: ").trim();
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
            try {
                int value = Integer.parseInt(readInputLine(scanner, prompt).trim());
                if (value >= minimum && value <= maximum) {
                    return value;
                }
            } catch (NumberFormatException ignored) {
                // Se vuelve a solicitar el dato cuando no es un entero válido.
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
            String input = readInputLine(scanner, prompt).trim().replace(',', '.');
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

    private static String readInputLine(Scanner scanner, String prompt) {
        printPrompt(prompt);
        if (!scanner.hasNextLine()) {
            throw new CsvValidationException(
                    "la entrada finalizó antes de completar la configuración.");
        }
        return scanner.nextLine();
    }

    private static void printPrompt(String prompt) {
        System.out.print("  " + prompt);
        System.out.flush();
    }

    private static void printInputSection(String title) {
        System.out.println();
        int fill = Math.max(1, INPUT_FIELD_WIDTH - title.length() - 5);
        System.out.println("┌─ " + title + " " + "─".repeat(fill) + "┐");
    }

    private static void printInputSectionEnd() {
        System.out.println();
        System.out.println("└" + "─".repeat(INPUT_FIELD_WIDTH - 2) + "┘");
    }
}

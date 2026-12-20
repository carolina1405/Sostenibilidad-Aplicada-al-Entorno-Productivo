package config;

import model.PowerPeriod;
import model.MinimumTaxApplicability;
import model.RegulatoryRule;
import model.RuleSource;
import model.TaxTreatment;

import java.io.IOException;
import java.io.Reader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.stream.Collectors;

public final class RuleCatalog {
    public static final Path DEFAULT_PATH =
            Path.of("resources", "config", "verified-pvpc-rules.properties");
    public static final Path EXAMPLE_PATH =
            Path.of("resources", "config", "example-pvpc-rules.properties");
    private static final List<String> SOURCE_TYPES =
            List.of("BOE", "CNMC", "REE", "CONTRACT", "INVOICE");

    private final List<RegulatoryRule> rules;

    private RuleCatalog(List<RegulatoryRule> rules) {
        this.rules = List.copyOf(rules);
    }

    public static RuleCatalog loadDefault() {
        return load(DEFAULT_PATH);
    }

    public static RuleCatalog loadExamples() {
        return load(EXAMPLE_PATH);
    }

    public static RuleCatalog load(Path path) {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException e) {
            throw new RuleConfigurationException("no se pudo leer el catálogo de reglas: " + path, e);
        }

        int count;
        try {
            count = Integer.parseInt(required(properties, "rule.count"));
        } catch (NumberFormatException e) {
            throw new RuleConfigurationException("rule.count debe ser un entero positivo.", e);
        }
        if (count < 0) {
            throw new RuleConfigurationException("rule.count no puede ser negativo.");
        }

        List<RegulatoryRule> rules = new ArrayList<>();
        for (int index = 1; index <= count; index++) {
            String prefix = "rule." + index + ".";
            EnumMap<PowerPeriod, BigDecimal> powerRates = new EnumMap<>(PowerPeriod.class);
            for (PowerPeriod period : List.of(PowerPeriod.P1, PowerPeriod.P2, PowerPeriod.P3)) {
                String key = prefix + "power." + period.name().toLowerCase();
                String value = properties.getProperty(key);
                if (value != null && !value.isBlank()) {
                    powerRates.put(period, decimal(value, key));
                }
            }
            String minimumText = properties.getProperty(prefix + "minimumIeeEurPerMWh", "").trim();
            Optional<BigDecimal> minimum = minimumText.isEmpty()
                    ? Optional.empty() : Optional.of(decimal(minimumText, prefix + "minimumIeeEurPerMWh"));

            List<RuleSource> structuredSources = readStructuredSources(properties, prefix);
            List<String> sources = new ArrayList<>();
            String sourceText = properties.getProperty(prefix + "sources", "");
            for (String source : sourceText.split("\\|")) {
                if (!source.isBlank()) {
                    sources.add(source.trim());
                }
            }
            if (sources.isEmpty()) {
                structuredSources.stream()
                        .map(source -> source.field() + ": " + source.reference()
                                + " (" + source.type() + ")")
                        .forEach(sources::add);
            }
            String verifiedText = required(properties, prefix + "verified");
            if (!verifiedText.equalsIgnoreCase("true") && !verifiedText.equalsIgnoreCase("false")) {
                throw new RuleConfigurationException(prefix + "verified debe ser true o false.");
            }
            LocalDate effectiveFrom = date(properties, prefix + "effectiveFrom");
            LocalDate effectiveUntilExclusive = date(properties, prefix + "effectiveUntilExclusive");
            if (!effectiveUntilExclusive.isAfter(effectiveFrom)) {
                throw new RuleConfigurationException(prefix
                        + "effectiveUntilExclusive debe ser posterior a effectiveFrom.");
            }
            String tariff = required(properties, prefix + "tariff");
            if (tariff.equalsIgnoreCase("2.0TD")
                    && (!powerRates.containsKey(PowerPeriod.P1) || !powerRates.containsKey(PowerPeriod.P2))) {
                throw new RuleConfigurationException(prefix
                        + "2.0TD debe definir las tarifas de potencia P1 y P2.");
            }
            if (sources.isEmpty() && !Boolean.parseBoolean(verifiedText)) {
                throw new RuleConfigurationException(prefix + "sources debe indicar al menos una fuente.");
            }
            String taxName = properties.getProperty(prefix + "indirectTaxName", "").trim();
            if (taxName.isEmpty()) {
                if (Boolean.parseBoolean(verifiedText)) {
                    throw new RuleConfigurationException(prefix
                            + "indirectTaxName es obligatorio para una regla verificada.");
                }
                taxName = "IVA";
            }
            String applicabilityText = properties.getProperty(
                    prefix + "minimumIeeApplicability", "UNKNOWN").trim().toUpperCase();
            MinimumTaxApplicability applicability;
            try {
                applicability = MinimumTaxApplicability.valueOf(applicabilityText);
            } catch (IllegalArgumentException e) {
                throw new RuleConfigurationException(prefix
                        + "minimumIeeApplicability debe ser NOT_APPLICABLE, CONDITIONAL o UNKNOWN.", e);
            }
            if (applicability == MinimumTaxApplicability.NOT_APPLICABLE && minimum.isPresent()) {
                throw new RuleConfigurationException(prefix
                        + "no puede configurar un mínimo IEE si minimumIeeApplicability es NOT_APPLICABLE.");
            }
            if (Boolean.parseBoolean(verifiedText)
                    && applicability == MinimumTaxApplicability.CONDITIONAL && minimum.isEmpty()) {
                throw new RuleConfigurationException(prefix
                        + "una regla verificada condicional debe indicar minimumIeeEurPerMWh.");
            }
            boolean verified = Boolean.parseBoolean(verifiedText);
            TaxTreatment energyTreatment = taxTreatment(properties, prefix, "energy",
                    new TaxTreatment(true, true), verified);
            TaxTreatment powerTreatment = taxTreatment(properties, prefix, "power",
                    new TaxTreatment(true, true), verified);
            TaxTreatment meterTreatment = taxTreatment(properties, prefix, "meter",
                    new TaxTreatment(false, true), verified);
            boolean ieeInIndirectTaxBase = booleanProperty(properties,
                    prefix + "electricityTaxSubjectToIndirectTax", true, verified);
            RegulatoryRule rule = new RegulatoryRule(
                    required(properties, prefix + "version"),
                    effectiveFrom,
                    effectiveUntilExclusive,
                    required(properties, prefix + "territory"),
                    tariff,
                    powerRates,
                    decimal(properties, prefix + "electricityTaxPercent"),
                    minimum,
                    decimal(properties, prefix + "vatPercent"),
                    decimal(properties, prefix + "meterRentalPerDay"),
                    positiveInt(properties, prefix + "esiosIndicatorId"),
                    geoId(properties, prefix + "esiosGeoId", verified),
                    required(properties, prefix + "zoneName"),
                    taxName,
                    applicability,
                    properties.getProperty(prefix + "minimumIeeCondition", "").trim(),
                    energyTreatment,
                    powerTreatment,
                    meterTreatment,
                    ieeInIndirectTaxBase,
                    verified,
                    sources,
                    structuredSources);
            if (rule.verified() && !rule.realReady()) {
                throw new RuleConfigurationException(prefix
                        + "no puede marcarse verified=true: faltan campos, aplicabilidad IEE "
                        + "o fuentes oficiales estructuradas por campo.");
            }
            rules.add(rule);
        }
        return new RuleCatalog(rules);
    }

    public boolean isEmpty() {
        return rules.isEmpty();
    }

    public List<String> availableTerritories(LocalDate date, String tariff) {
        return rules.stream()
                .filter(rule -> rule.tariff().equalsIgnoreCase(tariff))
                .filter(rule -> rule.covers(date))
                .map(RegulatoryRule::territory)
                .distinct()
                .toList();
    }

    private static List<RuleSource> readStructuredSources(Properties properties, String prefix) {
        String countValue = properties.getProperty(prefix + "source.count", "0").trim();
        int count;
        try {
            count = Integer.parseInt(countValue);
        } catch (NumberFormatException e) {
            throw new RuleConfigurationException(prefix + "source.count debe ser un entero no negativo.", e);
        }
        if (count < 0) {
            throw new RuleConfigurationException(prefix + "source.count no puede ser negativo.");
        }
        List<RuleSource> sources = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            String sourcePrefix = prefix + "source." + i + ".";
            String type = required(properties, sourcePrefix + "type").toUpperCase();
            if (!SOURCE_TYPES.contains(type)) {
                throw new RuleConfigurationException(sourcePrefix
                        + "type debe ser BOE, CNMC, REE, CONTRACT o INVOICE.");
            }
            String consultedDate = required(properties, sourcePrefix + "consultedDate");
            dateValue(consultedDate, sourcePrefix + "consultedDate");
            String publicationDate = properties.getProperty(sourcePrefix + "publicationDate", "").trim();
            if (!publicationDate.isEmpty()) {
                dateValue(publicationDate, sourcePrefix + "publicationDate");
            } else if (List.of("BOE", "CNMC", "REE").contains(type)) {
                throw new RuleConfigurationException(sourcePrefix
                        + "publicationDate es obligatorio para fuentes oficiales.");
            }
            sources.add(new RuleSource(
                    required(properties, sourcePrefix + "field"),
                    type,
                    required(properties, sourcePrefix + "reference"),
                    required(properties, sourcePrefix + "url"),
                    publicationDate,
                    consultedDate,
                    required(properties, sourcePrefix + "note")));
        }
        return List.copyOf(sources);
    }

    private static TaxTreatment taxTreatment(Properties properties, String prefix, String concept,
                                             TaxTreatment estimateDefault, boolean verified) {
        String base = prefix + "taxTreatment." + concept + ".";
        return new TaxTreatment(
                booleanProperty(properties, base + "electricityTaxable",
                        estimateDefault.electricityTaxable(), verified),
                booleanProperty(properties, base + "indirectTaxable",
                        estimateDefault.vatTaxable(), verified));
    }

    private static boolean booleanProperty(Properties properties, String key,
                                            boolean estimateDefault, boolean verified) {
        String value = properties.getProperty(key);
        if (value == null || value.isBlank()) {
            if (verified) {
                throw new RuleConfigurationException(key
                        + " es obligatorio en una regla verificada.");
            }
            return estimateDefault;
        }
        if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) {
            throw new RuleConfigurationException(key + " debe ser true o false.");
        }
        return Boolean.parseBoolean(value);
    }

    private static LocalDate dateValue(String value, String key) {
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new RuleConfigurationException(key + " debe tener formato ISO yyyy-MM-dd.", e);
        }
    }

    public RegulatoryRule select(LocalDate date, String territory, String tariff) {
        List<RegulatoryRule> matches = rules.stream()
                .filter(rule -> rule.territory().equalsIgnoreCase(territory))
                .filter(rule -> rule.tariff().equalsIgnoreCase(tariff))
                .filter(rule -> rule.covers(date))
                .toList();
        if (matches.isEmpty()) {
            if (rules.isEmpty()) {
                throw new RuleConfigurationException("no hay reglas verificadas en el catálogo; "
                        + "el modo real queda bloqueado hasta aportar reglas completas con fuentes oficiales.");
            }
            String territories = availableTerritories(date, tariff).stream()
                    .collect(Collectors.joining(", "));
            String detail = territories.isEmpty() ? ""
                    : " Territorios con reglas: " + territories + ".";
            throw new RuleConfigurationException("no hay reglas para " + tariff + " en "
                    + territory + " el " + date + "." + detail);
        }
        if (matches.size() > 1) {
            throw new RuleConfigurationException("hay reglas solapadas para "
                    + tariff + " en " + territory + " el " + date + ".");
        }
        return matches.get(0);
    }

    private static String required(Properties properties, String key) {
        String value = properties.getProperty(key);
        if (value == null || value.isBlank()) {
            throw new RuleConfigurationException("falta la propiedad obligatoria " + key + ".");
        }
        return value.trim();
    }

    private static BigDecimal decimal(Properties properties, String key) {
        return decimal(required(properties, key), key);
    }

    private static BigDecimal decimal(String value, String key) {
        try {
            BigDecimal decimal = new BigDecimal(value);
            if (decimal.signum() < 0) {
                throw new RuleConfigurationException(key + " no puede ser negativo.");
            }
            return decimal;
        } catch (NumberFormatException e) {
            throw new RuleConfigurationException(key + " debe ser un número decimal válido.", e);
        }
    }

    private static LocalDate date(Properties properties, String key) {
        try {
            return LocalDate.parse(required(properties, key));
        } catch (DateTimeParseException e) {
            throw new RuleConfigurationException(key + " debe tener formato ISO yyyy-MM-dd.", e);
        }
    }

    private static int positiveInt(Properties properties, String key) {
        try {
            int value = Integer.parseInt(required(properties, key));
            if (value <= 0) {
                throw new RuleConfigurationException(key + " debe ser positivo.");
            }
            return value;
        } catch (NumberFormatException e) {
            throw new RuleConfigurationException(key + " debe ser un entero positivo.", e);
        }
    }

    private static int geoId(Properties properties, String key, boolean verified) {
        try {
            int value = Integer.parseInt(required(properties, key));
            if (value < 0 || (value == 0 && verified)) {
                throw new RuleConfigurationException(key
                        + " debe ser positivo; solo una regla no verificada puede usar 0 "
                        + "como marcador de geoId pendiente.");
            }
            return value;
        } catch (NumberFormatException e) {
            throw new RuleConfigurationException(key + " debe ser un entero no negativo.", e);
        }
    }
}

package test;

import config.RuleCatalog;
import config.RuleConfigurationException;
import model.PowerPeriod;
import model.RegulatoryRule;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

public class RuleCatalogTest {
    public static void main(String[] args) throws IOException {
        RuleCatalog verifiedCatalog = RuleCatalog.loadDefault();
        try {
            verifiedCatalog.select(LocalDate.of(2026, 8, 1), "PENINSULA", "2.0TD");
            throw new AssertionError("el catálogo real debe permanecer bloqueado sin reglas verificadas");
        } catch (RuleConfigurationException expected) {
            if (!expected.getMessage().contains("modo real queda bloqueado")) {
                throw expected;
            }
        }

        RuleCatalog catalog = RuleCatalog.loadExamples();
        RegulatoryRule rule = catalog.select(LocalDate.of(2026, 8, 1), "PENINSULA", "2.0TD");
        if (!rule.version().equals("illustrative-2026-v3") || rule.verified()) {
            throw new AssertionError("el preset heredado debe identificarse como no verificado");
        }
        if (rule.electricityTaxPercent().compareTo(new BigDecimal("5.11269632")) != 0) {
            throw new AssertionError("el ejemplo debe usar el tipo general de IEE publicado por la AEAT");
        }
        if (!catalog.availableTerritories(LocalDate.of(2026, 8, 1), "2.0TD")
                .equals(List.of("PENINSULA", "CANARY_ISLANDS", "BALEARES", "CEUTA", "MELILLA"))) {
            throw new AssertionError("el catálogo de ejemplo debe exponer las zonas ESIOS");
        }
        RegulatoryRule canaryRule = catalog.select(
                LocalDate.of(2026, 8, 1), "CANARY_ISLANDS", "2.0TD");
        RegulatoryRule balearesRule = catalog.select(
                LocalDate.of(2026, 8, 1), "BALEARES", "2.0TD");
        RegulatoryRule ceutaRule = catalog.select(
                LocalDate.of(2026, 8, 1), "CEUTA", "2.0TD");
        RegulatoryRule melillaRule = catalog.select(
                LocalDate.of(2026, 8, 1), "MELILLA", "2.0TD");
        if (canaryRule.verified() || canaryRule.esiosGeoId() != 8742
                || !canaryRule.indirectTaxName().equals("IGIC")
                || balearesRule.verified() || balearesRule.esiosGeoId() != 8743
                || ceutaRule.verified() || ceutaRule.esiosGeoId() != 8744
                || melillaRule.verified() || melillaRule.esiosGeoId() != 8745
                || !ceutaRule.indirectTaxName().equals("IPSI")
                || !melillaRule.indirectTaxName().equals("IPSI")) {
            throw new AssertionError("las zonas deben usar el geoId ESIOS confirmado y seguir no verificadas");
        }
        if (rule.esiosIndicatorId() != 1001 || rule.esiosGeoId() != 8741
                || !rule.powerRatesPerKwDay().containsKey(PowerPeriod.P1)
                || !rule.powerRatesPerKwDay().containsKey(PowerPeriod.P2)
                || rule.powerRatesPerKwDay().get(PowerPeriod.P3)
                .compareTo(new BigDecimal("0.00198746")) != 0
                || rule.powerRatesPerKwDay().get(PowerPeriod.P1)
                .compareTo(new BigDecimal("0.07590250")) != 0
                || rule.powerRatesPerKwDay().get(PowerPeriod.P2)
                .compareTo(new BigDecimal("0.00198746")) != 0
                || rule.meterRentalPerDay().compareTo(new BigDecimal("0.02663014")) != 0) {
            throw new AssertionError("faltan parámetros 2.0TD o ESIOS en la regla");
        }
        try {
            catalog.select(LocalDate.of(2027, 1, 1), "PENINSULA", "2.0TD");
            throw new AssertionError("una regla caducada no debe aplicarse a 2027");
        } catch (RuleConfigurationException expected) {
            if (!expected.getMessage().contains("no hay reglas")) {
                throw expected;
            }
        }
        if (rule.sources().stream().noneMatch(source -> source.contains("BOE-A-2025-26348"))
                || rule.sources().stream().noneMatch(source -> source.contains("vigencia actual no confirmada"))) {
            throw new AssertionError("deben documentarse las fuentes y límites de los valores ilustrativos");
        }
        if (rule.minimumElectricityTaxPerMWh().isPresent()) {
            throw new AssertionError("el mínimo IEE debe permanecer sin aplicar por defecto");
        }
        testVersionBoundary();
        testOverlappingRulesRejected();
        testVerifiedRuleRequiresStructuredSources();
        testVerifiedRuleRequiresPositiveGeoId();
        testCompleteStructuredRuleCanBeVerified();
        testTerritoryTaxNames();
        System.out.println("RuleCatalogTest: OK");
    }

    private static void testVersionBoundary() throws IOException {
        Path config = Files.createTempFile("pvpc-rules-", ".properties");
        try {
            Files.writeString(config, """
                    rule.count=2
                    rule.1.version=synthetic-before
                    rule.1.effectiveFrom=2025-01-01
                    rule.1.effectiveUntilExclusive=2026-01-01
                    rule.1.territory=PENINSULA
                    rule.1.tariff=2.0TD
                    rule.1.power.p1=0.1
                    rule.1.power.p2=0.2
                    rule.1.electricityTaxPercent=5
                    rule.1.vatPercent=21
                    rule.1.meterRentalPerDay=0.02
                    rule.1.esiosIndicatorId=1001
                    rule.1.esiosGeoId=8741
                    rule.1.zoneName=Península
                    rule.1.verified=false
                    rule.1.sources=fixture sintético
                    rule.2.version=synthetic-after
                    rule.2.effectiveFrom=2026-01-01
                    rule.2.effectiveUntilExclusive=2027-01-01
                    rule.2.territory=PENINSULA
                    rule.2.tariff=2.0TD
                    rule.2.power.p1=0.3
                    rule.2.power.p2=0.4
                    rule.2.electricityTaxPercent=4
                    rule.2.vatPercent=10
                    rule.2.meterRentalPerDay=0.03
                    rule.2.esiosIndicatorId=1001
                    rule.2.esiosGeoId=8741
                    rule.2.zoneName=Península
                    rule.2.verified=false
                    rule.2.sources=fixture sintético
                    """, StandardCharsets.UTF_8);
            RuleCatalog catalog = RuleCatalog.load(config);
            RegulatoryRule before = catalog.select(
                    LocalDate.of(2025, 12, 31), "PENINSULA", "2.0TD");
            RegulatoryRule after = catalog.select(
                    LocalDate.of(2026, 1, 1), "PENINSULA", "2.0TD");
            if (!before.version().equals("synthetic-before")
                    || !after.version().equals("synthetic-after")
                    || before.electricityTaxPercent().compareTo(new BigDecimal("5")) != 0
                    || after.vatPercent().compareTo(new BigDecimal("10")) != 0) {
                throw new AssertionError("debe seleccionar los tipos fiscales y versión por vigencia");
            }
        } finally {
            Files.deleteIfExists(config);
        }
    }

    private static void testOverlappingRulesRejected() throws IOException {
        Path config = Files.createTempFile("pvpc-overlap-", ".properties");
        try {
            String contents = "rule.count=2\n"
                    + syntheticRule("rule.1", "overlap-one")
                    + syntheticRule("rule.2", "overlap-two");
            Files.writeString(config, contents, StandardCharsets.UTF_8);
            RuleCatalog catalog = RuleCatalog.load(config);
            try {
                catalog.select(LocalDate.of(2026, 8, 1), "PENINSULA", "2.0TD");
                throw new AssertionError("las reglas solapadas deben rechazarse");
            } catch (RuleConfigurationException expected) {
                if (!expected.getMessage().contains("solapadas")) {
                    throw expected;
                }
            }
        } finally {
            Files.deleteIfExists(config);
        }
    }

    private static String syntheticRule(String prefix, String version) {
        return prefix + ".version=" + version + "\n"
                + prefix + ".effectiveFrom=2026-01-01\n"
                + prefix + ".effectiveUntilExclusive=2027-01-01\n"
                + prefix + ".territory=PENINSULA\n"
                + prefix + ".tariff=2.0TD\n"
                + prefix + ".power.p1=0.1\n"
                + prefix + ".power.p2=0.2\n"
                + prefix + ".electricityTaxPercent=5\n"
                + prefix + ".minimumIeeEurPerMWh=\n"
                + prefix + ".minimumIeeApplicability=NOT_APPLICABLE\n"
                + prefix + ".vatPercent=21\n"
                + prefix + ".indirectTaxName=IVA\n"
                + prefix + ".meterRentalPerDay=0.02\n"
                + prefix + ".taxTreatment.energy.electricityTaxable=true\n"
                + prefix + ".taxTreatment.energy.indirectTaxable=true\n"
                + prefix + ".taxTreatment.power.electricityTaxable=true\n"
                + prefix + ".taxTreatment.power.indirectTaxable=true\n"
                + prefix + ".taxTreatment.meter.electricityTaxable=false\n"
                + prefix + ".taxTreatment.meter.indirectTaxable=true\n"
                + prefix + ".electricityTaxSubjectToIndirectTax=true\n"
                + prefix + ".esiosIndicatorId=1001\n"
                + prefix + ".esiosGeoId=8741\n"
                + prefix + ".zoneName=Península\n"
                + prefix + ".verified=false\n"
                + prefix + ".sources=fixture sintético\n";
    }

    private static void testVerifiedRuleRequiresStructuredSources() throws IOException {
        Path config = Files.createTempFile("pvpc-unverified-source-", ".properties");
        try {
            String rule = syntheticRule("rule.1", "incomplete")
                    .replace("rule.1.verified=false", "rule.1.verified=true");
            Files.writeString(config, "rule.count=1\n" + rule, StandardCharsets.UTF_8);
            try {
                RuleCatalog.load(config);
                throw new AssertionError("una regla sin fuentes por campo no puede declararse verificada");
            } catch (RuleConfigurationException expected) {
                if (!expected.getMessage().contains("fuentes oficiales estructuradas")) {
                    throw expected;
                }
            }
        } finally {
            Files.deleteIfExists(config);
        }
    }

    private static void testVerifiedRuleRequiresPositiveGeoId() throws IOException {
        Path config = Files.createTempFile("pvpc-verified-geo-", ".properties");
        try {
            String rule = syntheticRule("rule.1", "verified-without-geo")
                    .replace("rule.1.esiosGeoId=8741", "rule.1.esiosGeoId=0")
                    .replace("rule.1.verified=false", "rule.1.verified=true");
            Files.writeString(config, "rule.count=1\n" + rule + syntheticSources(),
                    StandardCharsets.UTF_8);
            try {
                RuleCatalog.load(config);
                throw new AssertionError("una regla verificada no puede usar geoId pendiente");
            } catch (RuleConfigurationException expected) {
                if (!expected.getMessage().contains("geoId pendiente")) {
                    throw expected;
                }
            }
        } finally {
            Files.deleteIfExists(config);
        }
    }

    private static void testTerritoryTaxNames() {
        if (!RegulatoryRule.indirectTaxNameForTerritory("PENINSULA").equals("IVA")
                || !RegulatoryRule.indirectTaxNameForTerritory("CANARY_ISLANDS").equals("IGIC")
                || !RegulatoryRule.indirectTaxNameForTerritory("CEUTA").equals("IPSI")
                || !RegulatoryRule.indirectTaxNameForTerritory("MELILLA").equals("IPSI")
                || !RegulatoryRule.indirectTaxNameForTerritory("CEUTA_MELILLA").equals("IPSI")
                || !RegulatoryRule.indirectTaxNameForTerritory("UNKNOWN").isEmpty()) {
            throw new AssertionError("el impuesto indirecto debe corresponder al territorio");
        }
    }

    private static void testCompleteStructuredRuleCanBeVerified() throws IOException {
        Path config = Files.createTempFile("pvpc-verified-fixture-", ".properties");
        try {
            String rule = syntheticRule("rule.1", "verified-fixture")
                    .replace("rule.1.verified=false", "rule.1.verified=true");
            Files.writeString(config, "rule.count=1\n" + rule + syntheticSources(),
                    StandardCharsets.UTF_8);
            RegulatoryRule loaded = RuleCatalog.load(config)
                    .select(LocalDate.of(2026, 8, 1), "PENINSULA", "2.0TD");
            if (!loaded.realReady()) {
                throw new AssertionError("debe aceptar fixtures con fuentes por cada campo requerido");
            }
        } finally {
            Files.deleteIfExists(config);
        }
    }

    private static String syntheticSources() {
        List<String> fields = List.of("power.p1", "power.p2", "iee", "minimumIee",
                "indirectTax", "meterRental", "esiosIndicator", "esiosGeo",
                "taxTreatment.energy", "taxTreatment.power", "taxTreatment.meter",
                "indirectTaxBase", "effectiveFrom", "effectiveUntilExclusive",
                "territory", "tariff");
        List<String> lines = new ArrayList<>();
        lines.add("rule.1.source.count=" + fields.size());
        for (int i = 0; i < fields.size(); i++) {
            String sourcePrefix = "rule.1.source." + (i + 1) + ".";
            String field = fields.get(i);
            String type = field.equals("meterRental") ? "CONTRACT"
                    : field.equals("esiosIndicator") || field.equals("esiosGeo") ? "REE"
                    : field.startsWith("power.") ? "CNMC" : "BOE";
            lines.add(sourcePrefix + "field=" + field);
            lines.add(sourcePrefix + "type=" + type);
            lines.add(sourcePrefix + "reference=synthetic fixture");
            lines.add(sourcePrefix + "url=https://example.invalid/source");
            lines.add(sourcePrefix + "publicationDate="
                    + (List.of("BOE", "CNMC", "REE").contains(type) ? "2026-01-01" : ""));
            lines.add(sourcePrefix + "consultedDate=2026-01-02");
            lines.add(sourcePrefix + "note=synthetic test input");
        }
        return String.join("\n", lines) + "\n";
    }
}

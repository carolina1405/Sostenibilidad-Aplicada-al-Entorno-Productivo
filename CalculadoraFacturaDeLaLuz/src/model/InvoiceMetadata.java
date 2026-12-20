package model;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record InvoiceMetadata(
        String rulesVersion,
        List<String> ruleSources,
        boolean rulesVerified,
        String territory,
        String tariff,
        int esiosIndicatorId,
        int esiosGeoId,
        String esiosZoneName,
        Instant esiosRangeStart,
        Instant esiosRangeEnd,
        Map<String, String> inputs,
        String calculationMode,
        List<RuleSource> structuredRuleSources,
        String indirectTaxName,
        String minimumTaxApplicability,
        String minimumTaxCondition) {

    public InvoiceMetadata(String rulesVersion, List<String> ruleSources, boolean rulesVerified,
                           String territory, String tariff, int esiosIndicatorId, int esiosGeoId,
                           String esiosZoneName, Instant esiosRangeStart, Instant esiosRangeEnd,
                           Map<String, String> inputs) {
        this(rulesVersion, ruleSources, rulesVerified, territory, tariff, esiosIndicatorId,
                esiosGeoId, esiosZoneName, esiosRangeStart, esiosRangeEnd, inputs,
                "estimate", List.of(), "IVA", "UNKNOWN", "");
    }

    public InvoiceMetadata {
        rulesVersion = rulesVersion == null ? "no especificada" : rulesVersion;
        ruleSources = ruleSources == null ? List.of() : List.copyOf(ruleSources);
        territory = territory == null ? "no especificado" : territory;
        tariff = tariff == null ? "no especificada" : tariff;
        esiosZoneName = esiosZoneName == null ? "no especificada" : esiosZoneName;
        inputs = inputs == null ? Map.of() : Map.copyOf(inputs);
        calculationMode = calculationMode == null ? "estimate" : calculationMode;
        structuredRuleSources = structuredRuleSources == null
                ? List.of() : List.copyOf(structuredRuleSources);
        indirectTaxName = indirectTaxName == null || indirectTaxName.isBlank()
                ? "IVA" : indirectTaxName;
        minimumTaxApplicability = minimumTaxApplicability == null
                ? "UNKNOWN" : minimumTaxApplicability;
        minimumTaxCondition = minimumTaxCondition == null ? "" : minimumTaxCondition;
    }

    public static InvoiceMetadata legacy() {
        return new InvoiceMetadata("legacy-no-audit", List.of(), false, "no especificado",
                "no especificada", 0, 0, "no especificada", null, null, Map.of(),
                "estimate", List.of(), "IVA", "UNKNOWN", "");
    }

    public boolean realVerified() {
        if (!calculationMode.equalsIgnoreCase("real") || !rulesVerified) {
            return false;
        }
        String expectedTaxName = RegulatoryRule.indirectTaxNameForTerritory(territory);
        if (rulesVersion.isBlank() || expectedTaxName.isEmpty()
                || !expectedTaxName.equalsIgnoreCase(indirectTaxName)
                || esiosIndicatorId <= 0 || esiosGeoId <= 0) {
            return false;
        }
        if (minimumTaxApplicability.equalsIgnoreCase("UNKNOWN")
                || (minimumTaxApplicability.equalsIgnoreCase("CONDITIONAL")
                && minimumTaxCondition.isBlank())) {
            return false;
        }
        List<String> requiredFields = new java.util.ArrayList<>(List.of(
                "power.p1", "power.p2", "iee", "minimumIee", "indirectTax",
                "meterRental", "esiosIndicator", "esiosGeo"));
        requiredFields.addAll(List.of("taxTreatment.energy", "taxTreatment.power",
                "taxTreatment.meter", "indirectTaxBase", "effectiveFrom",
                "effectiveUntilExclusive", "territory", "tariff"));
        return requiredFields.stream().allMatch(field -> structuredRuleSources.stream()
                .anyMatch(source -> field.equals(source.field())
                        && source.isValidForRealRule()));
    }
}

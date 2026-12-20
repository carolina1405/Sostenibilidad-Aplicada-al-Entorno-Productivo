package model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public record RegulatoryRule(
        String version,
        LocalDate effectiveFrom,
        LocalDate effectiveUntilExclusive,
        String territory,
        String tariff,
        Map<PowerPeriod, BigDecimal> powerRatesPerKwDay,
        BigDecimal electricityTaxPercent,
        Optional<BigDecimal> minimumElectricityTaxPerMWh,
        BigDecimal vatPercent,
        BigDecimal meterRentalPerDay,
        int esiosIndicatorId,
        int esiosGeoId,
        String zoneName,
        String indirectTaxName,
        MinimumTaxApplicability minimumTaxApplicability,
        String minimumTaxCondition,
        TaxTreatment energyTaxTreatment,
        TaxTreatment powerTaxTreatment,
        TaxTreatment meterTaxTreatment,
        boolean electricityTaxSubjectToIndirectTax,
        boolean verified,
        List<String> sources,
        List<RuleSource> structuredSources) {

    public RegulatoryRule {
        powerRatesPerKwDay = powerRatesPerKwDay == null ? null
                : immutablePowerRates(powerRatesPerKwDay);
        minimumElectricityTaxPerMWh = minimumElectricityTaxPerMWh == null
                ? Optional.empty() : minimumElectricityTaxPerMWh;
        sources = sources == null ? List.of() : List.copyOf(sources);
        minimumTaxApplicability = minimumTaxApplicability == null
                ? MinimumTaxApplicability.UNKNOWN : minimumTaxApplicability;
        minimumTaxCondition = minimumTaxCondition == null ? "" : minimumTaxCondition;
        structuredSources = structuredSources == null ? List.of() : List.copyOf(structuredSources);
    }

    private static Map<PowerPeriod, BigDecimal> immutablePowerRates(
            Map<PowerPeriod, BigDecimal> rates) {
        EnumMap<PowerPeriod, BigDecimal> copy = new EnumMap<>(PowerPeriod.class);
        copy.putAll(rates);
        return Collections.unmodifiableMap(copy);
    }

    public boolean covers(LocalDate date) {
        return !date.isBefore(effectiveFrom) && date.isBefore(effectiveUntilExclusive);
    }

    public boolean realReady() {
        if (!verified || structuredSources.isEmpty() || minimumTaxApplicability == MinimumTaxApplicability.UNKNOWN
                || (minimumTaxApplicability == MinimumTaxApplicability.CONDITIONAL
                && minimumTaxCondition.isBlank())) {
            return false;
        }
        String expectedTaxName = indirectTaxNameForTerritory(territory);
        if (expectedTaxName.isEmpty() || !expectedTaxName.equalsIgnoreCase(indirectTaxName)
                || !powerRatesPerKwDay.containsKey(PowerPeriod.P1)
                || !powerRatesPerKwDay.containsKey(PowerPeriod.P2)
                || powerRatesPerKwDay.get(PowerPeriod.P1) == null
                || powerRatesPerKwDay.get(PowerPeriod.P2) == null
                || electricityTaxPercent == null || vatPercent == null
                || meterRentalPerDay == null || zoneName == null || zoneName.isBlank()
                || energyTaxTreatment == null || powerTaxTreatment == null
                || meterTaxTreatment == null || esiosIndicatorId <= 0 || esiosGeoId <= 0
                || effectiveFrom == null || effectiveUntilExclusive == null) {
            return false;
        }
        if (minimumTaxApplicability == MinimumTaxApplicability.NOT_APPLICABLE
                && minimumElectricityTaxPerMWh.isPresent()) {
            return false;
        }
        if (minimumTaxApplicability == MinimumTaxApplicability.CONDITIONAL
                && minimumElectricityTaxPerMWh.isEmpty()) {
            return false;
        }
        List<String> requiredFields = new java.util.ArrayList<>(List.of(
                "power.p1", "power.p2", "iee", "minimumIee", "indirectTax",
                "meterRental", "esiosIndicator", "esiosGeo", "taxTreatment.energy",
                "taxTreatment.power", "taxTreatment.meter", "indirectTaxBase",
                "effectiveFrom", "effectiveUntilExclusive", "territory", "tariff"));
        if (powerRatesPerKwDay.containsKey(PowerPeriod.P3)) {
            requiredFields.add("power.p3");
        }
        return requiredFields.stream().allMatch(field -> structuredSources.stream()
                .anyMatch(source -> field.equals(source.field())
                        && source.isValidForRealRule()));
    }

    public static String indirectTaxNameForTerritory(String territory) {
        if (territory == null) {
            return "";
        }
        return switch (territory.toUpperCase(java.util.Locale.ROOT)) {
            case "PENINSULA", "BALEARES" -> "IVA";
            case "CANARY_ISLANDS" -> "IGIC";
            case "CEUTA", "MELILLA", "CEUTA_MELILLA" -> "IPSI";
            default -> "";
        };
    }
}

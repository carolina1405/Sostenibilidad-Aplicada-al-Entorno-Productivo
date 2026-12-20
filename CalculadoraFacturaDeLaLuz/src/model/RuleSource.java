package model;

public record RuleSource(
        String field,
        String type,
        String reference,
        String url,
        String publicationDate,
        String consultedDate,
        String note) {

    public boolean isValidForRealRule() {
        if (field == null || type == null || reference == null || reference.isBlank()
                || url == null || url.isBlank() || consultedDate == null || consultedDate.isBlank()
                || note == null || note.isBlank()) {
            return false;
        }
        boolean official = ListTypes.OFFICIAL.contains(type);
        if (official && (publicationDate == null || publicationDate.isBlank())) {
            return false;
        }
        if (field.equals("esiosIndicator") || field.equals("esiosGeo")) {
            return type.equals("REE");
        }
        if (field.startsWith("power.")) {
            return type.equals("CNMC") || type.equals("BOE");
        }
        if (field.equals("meterRental")) {
            return official || type.equals("CONTRACT") || type.equals("INVOICE");
        }
        if (ListTypes.REGULATORY_FIELDS.contains(field)) {
            return type.equals("BOE") || type.equals("CNMC");
        }
        return false;
    }

    private static final class ListTypes {
        private static final java.util.List<String> OFFICIAL =
                java.util.List.of("BOE", "CNMC", "REE");
        private static final java.util.List<String> REGULATORY_FIELDS = java.util.List.of(
                "iee", "minimumIee", "indirectTax", "taxTreatment.energy",
                "taxTreatment.power", "taxTreatment.meter", "indirectTaxBase",
                "effectiveFrom", "effectiveUntilExclusive", "territory", "tariff");
    }
}

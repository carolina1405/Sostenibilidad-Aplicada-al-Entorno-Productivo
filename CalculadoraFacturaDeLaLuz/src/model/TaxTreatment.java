package model;

public record TaxTreatment(boolean electricityTaxable, boolean vatTaxable) {
    public static TaxTreatment none() {
        return new TaxTreatment(false, false);
    }

    public static TaxTreatment vatOnly() {
        return new TaxTreatment(false, true);
    }

    public static TaxTreatment electricityAndVat() {
        return new TaxTreatment(true, true);
    }
}

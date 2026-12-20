package model;

import java.math.BigDecimal;
import java.util.Optional;

public record TaxRegime(
        BigDecimal electricityTaxPercent,
        BigDecimal vatPercent,
        Optional<BigDecimal> minimumElectricityTaxPerMWh,
        boolean electricityTaxSubjectToVat,
        TaxTreatment energyTreatment,
        TaxTreatment powerTreatment) {

    public static TaxRegime simple(BigDecimal electricityTaxPercent, BigDecimal vatPercent) {
        return new TaxRegime(electricityTaxPercent, vatPercent, Optional.empty(), true,
                TaxTreatment.electricityAndVat(), TaxTreatment.electricityAndVat());
    }
}

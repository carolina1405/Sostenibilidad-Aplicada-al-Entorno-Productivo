package model;

import java.math.BigDecimal;

public record AdditionalCharge(
        String code,
        String description,
        BigDecimal amount,
        TaxTreatment taxTreatment) {
}

package model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public record InvoiceRequest(
        BillingPeriod billingPeriod,
        List<ConsumptionRecord> consumptionRecords,
        Map<Instant, BigDecimal> pricesPerKwh,
        PowerTariff powerTariff,
        BigDecimal meterRentalPerDay,
        TaxTreatment meterRentalTaxTreatment,
        TaxRegime taxRegime,
        List<AdditionalCharge> additionalCharges,
        CoveragePolicy coveragePolicy,
        RoundingPolicy roundingPolicy) {

    public InvoiceRequest {
        consumptionRecords = consumptionRecords == null ? null
                : Collections.unmodifiableList(new ArrayList<>(consumptionRecords));
        pricesPerKwh = pricesPerKwh == null ? null
                : Collections.unmodifiableMap(new HashMap<>(pricesPerKwh));
        additionalCharges = additionalCharges == null ? null
                : Collections.unmodifiableList(new ArrayList<>(additionalCharges));
    }
}

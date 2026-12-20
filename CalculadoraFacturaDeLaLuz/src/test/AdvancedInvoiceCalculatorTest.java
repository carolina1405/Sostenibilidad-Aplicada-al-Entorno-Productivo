package test;

import model.AdditionalCharge;
import model.BillingPeriod;
import model.ConsumptionRecord;
import model.CoveragePolicy;
import model.InvoiceRequest;
import model.InvoiceResult;
import model.InvoiceMetadata;
import model.PowerPeriod;
import model.PowerTariff;
import model.RoundingPolicy;
import model.TaxRegime;
import model.TaxTreatment;
import service.InvoiceCalculationException;
import service.InvoiceCalculator;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class AdvancedInvoiceCalculatorTest {
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final InvoiceCalculator CALCULATOR = new InvoiceCalculator();

    public static void main(String[] args) {
        testSpringDstHas23Hours();
        testAutumnDstHas25HoursAndRepeatedLocalHour();
        testIncompleteCalendarMonthIsReportedOrRejected();
        testPowerPeriodsAndAdditionalTaxTreatment();
        testZeroConsumptionAndRoundingPolicies();
        System.out.println("AdvancedInvoiceCalculatorTest: OK");
    }

    private static void testSpringDstHas23Hours() {
        InvoiceResult result = calculateCompleteLocalDay(LocalDate.of(2026, 3, 29));
        assertEquals(23, result.expectedHourlyReadings(), "horas esperadas en cambio de primavera");
        assertEquals(23, result.totalConsumption().intValueExact(), "consumo en cambio de primavera");
        if (!result.coverageComplete()) {
            throw new AssertionError("el día de cambio de hora de primavera debería estar completo");
        }
    }

    private static void testAutumnDstHas25HoursAndRepeatedLocalHour() {
        InvoiceResult result = calculateCompleteLocalDay(LocalDate.of(2026, 10, 25));
        assertEquals(25, result.expectedHourlyReadings(), "horas esperadas en cambio de otoño");
        long repeatedHourCount = result.hourlyRecords().stream()
                .filter(hour -> hour.timestamp().atZone(MADRID).getHour() == 2)
                .count();
        assertEquals(2, repeatedHourCount, "hora local repetida en otoño");
    }

    private static InvoiceResult calculateCompleteLocalDay(LocalDate day) {
        BillingPeriod period = new BillingPeriod(day, day.plusDays(1), MADRID);
        List<ConsumptionRecord> readings = new ArrayList<>();
        Map<Instant, BigDecimal> prices = new HashMap<>();
        for (Instant hour = period.startInclusive(); hour.isBefore(period.endExclusive());
             hour = hour.plusSeconds(3600)) {
            readings.add(new ConsumptionRecord(hour, BigDecimal.ONE));
            prices.put(hour, new BigDecimal("0.10"));
        }
        return CALCULATOR.calculate(request(period, readings, prices,
                PowerTariff.singlePeriod(BigDecimal.ZERO, BigDecimal.ZERO),
                BigDecimal.ZERO, TaxTreatment.none(),
                TaxRegime.simple(BigDecimal.ZERO, BigDecimal.ZERO),
                List.of(), CoveragePolicy.REQUIRE_COMPLETE, RoundingPolicy.UNROUNDED_TAX_BASES));
    }

    private static void testIncompleteCalendarMonthIsReportedOrRejected() {
        BillingPeriod month = BillingPeriod.forMonth(YearMonth.of(2026, 8), MADRID);
        Instant onlyReading = Instant.parse("2026-08-10T08:00:00Z");
        List<ConsumptionRecord> readings =
                List.of(new ConsumptionRecord(onlyReading, new BigDecimal("0.5")));
        Map<Instant, BigDecimal> prices = Map.of(onlyReading, new BigDecimal("0.20"));

        InvoiceResult partial = CALCULATOR.calculate(request(month, readings, prices,
                PowerTariff.singlePeriod(new BigDecimal("3"), new BigDecimal("0.10")),
                new BigDecimal("0.05"), TaxTreatment.vatOnly(),
                TaxRegime.simple(BigDecimal.ZERO, BigDecimal.ZERO),
                List.of(), CoveragePolicy.REPORT_INCOMPLETE, RoundingPolicy.UNROUNDED_TAX_BASES));
        assertEquals(31, partial.billingPeriod().billableDays(), "días del mes completo");
        assertEquals(744, partial.expectedHourlyReadings(), "horas del mes completo");
        assertEquals(1, partial.registeredHourlyReadings(), "lecturas observadas");
        assertDecimal("1.55", partial.meterRental(), "alquiler del mes completo");
        if (partial.warnings().isEmpty()) {
            throw new AssertionError("la cobertura parcial debe producir una advertencia");
        }

        assertRejected(() -> CALCULATOR.calculate(request(month, readings, prices,
                PowerTariff.singlePeriod(new BigDecimal("3"), new BigDecimal("0.10")),
                BigDecimal.ZERO, TaxTreatment.vatOnly(),
                TaxRegime.simple(BigDecimal.ZERO, BigDecimal.ZERO),
                List.of(), CoveragePolicy.REQUIRE_COMPLETE, RoundingPolicy.UNROUNDED_TAX_BASES)));
    }

    private static void testPowerPeriodsAndAdditionalTaxTreatment() {
        Instant hour = Instant.parse("2026-08-10T08:00:00Z");
        BillingPeriod period = new BillingPeriod(
                LocalDate.of(2026, 8, 10), LocalDate.of(2026, 8, 11), MADRID);
        PowerTariff power = new PowerTariff(
                Map.of(PowerPeriod.P1, new BigDecimal("3"),
                        PowerPeriod.P3, new BigDecimal("2")),
                Map.of(PowerPeriod.P1, new BigDecimal("0.10"),
                        PowerPeriod.P3, new BigDecimal("0.20")));
        AdditionalCharge surcharge = new AdditionalCharge(
                "OTHER", "Cargo sujeto a ambos impuestos", new BigDecimal("0.50"),
                TaxTreatment.electricityAndVat());

        InvoiceRequest minimumRequest = request(period,
                List.of(new ConsumptionRecord(hour, BigDecimal.ONE)),
                Map.of(hour, new BigDecimal("0.10")),
                power, BigDecimal.ZERO, TaxTreatment.none(),
                new TaxRegime(BigDecimal.TEN, new BigDecimal("21"),
                        Optional.of(new BigDecimal("200")), true,
                        TaxTreatment.electricityAndVat(), TaxTreatment.electricityAndVat()),
                List.of(surcharge), CoveragePolicy.REPORT_INCOMPLETE,
                RoundingPolicy.UNROUNDED_TAX_BASES);
        try {
            CALCULATOR.calculate(minimumRequest);
            throw new AssertionError("el mínimo IEE debe exigir confirmación explícita");
        } catch (InvoiceCalculationException expected) {
            if (!expected.getMessage().contains("confirmación explícita")) {
                throw expected;
            }
        }
        InvoiceResult result = CALCULATOR.calculate(withMinimumConfirmed(minimumRequest));

        assertDecimal("0.70", result.powerCost(), "potencia por tramos");
        assertDecimal("0.20", result.electricityTax(), "mínimo del impuesto eléctrico");
        assertDecimal("0.10", result.energyCost(), "energía");
        assertDecimal("0.32", result.vat(), "IVA sobre conceptos configurados");
        if (result.warnings().stream().anyMatch(warning -> warning.contains("elegibilidad"))) {
            throw new AssertionError("el mínimo IEE confirmado no debe generar aviso de elegibilidad");
        }
        if (result.lines().stream().noneMatch(line -> line.code().equals("POWER_P3"))) {
            throw new AssertionError("debe conservarse el desglose de potencia P3");
        }
    }

    private static void testZeroConsumptionAndRoundingPolicies() {
        Instant hour = Instant.parse("2026-08-10T08:00:00Z");
        BillingPeriod day = new BillingPeriod(
                LocalDate.of(2026, 8, 10), LocalDate.of(2026, 8, 11), MADRID);
        InvoiceResult zero = CALCULATOR.calculate(request(day,
                List.of(new ConsumptionRecord(hour, BigDecimal.ZERO)),
                Map.of(hour, new BigDecimal("0.10")),
                PowerTariff.singlePeriod(BigDecimal.ZERO, BigDecimal.ZERO),
                BigDecimal.ZERO, TaxTreatment.none(),
                TaxRegime.simple(BigDecimal.ZERO, BigDecimal.ZERO),
                List.of(), CoveragePolicy.REPORT_INCOMPLETE,
                RoundingPolicy.UNROUNDED_TAX_BASES));
        if (zero.weightedAverage().isPresent()) {
            throw new AssertionError("el promedio ponderado debe ser N/D si el consumo es cero");
        }
        assertDecimal("0.00", zero.energyCost(), "energía con consumo cero");

        BillingPeriod observedDay = new BillingPeriod(
                LocalDate.of(2026, 8, 10), LocalDate.of(2026, 8, 11), MADRID);
        List<ConsumptionRecord> readings =
                List.of(new ConsumptionRecord(hour, BigDecimal.ONE));
        Map<Instant, BigDecimal> prices = Map.of(hour, new BigDecimal("0.005"));
        PowerTariff smallPower = PowerTariff.singlePeriod(
                new BigDecimal("0.05"), new BigDecimal("0.10"));
        TaxRegime highTax = TaxRegime.simple(new BigDecimal("100"), BigDecimal.ZERO);

        InvoiceResult unroundedBases = CALCULATOR.calculate(request(observedDay, readings, prices,
                smallPower, BigDecimal.ZERO, TaxTreatment.none(), highTax, List.of(),
                CoveragePolicy.REPORT_INCOMPLETE, RoundingPolicy.UNROUNDED_TAX_BASES));
        InvoiceResult roundedBases = CALCULATOR.calculate(request(observedDay, readings, prices,
                smallPower, BigDecimal.ZERO, TaxTreatment.none(), highTax, List.of(),
                CoveragePolicy.REPORT_INCOMPLETE, RoundingPolicy.ROUNDED_TAX_BASES));
        assertDecimal("0.01", unroundedBases.electricityTax(), "impuesto con base sin redondear");
        assertDecimal("0.02", roundedBases.electricityTax(), "impuesto con base redondeada");
    }

    private static InvoiceRequest request(
            BillingPeriod period,
            List<ConsumptionRecord> readings,
            Map<Instant, BigDecimal> prices,
            PowerTariff power,
            BigDecimal meterRentalPerDay,
            TaxTreatment meterTreatment,
            TaxRegime taxRegime,
            List<AdditionalCharge> additional,
            CoveragePolicy coverage,
            RoundingPolicy rounding) {
        return new InvoiceRequest(period, readings, prices, power, meterRentalPerDay,
                meterTreatment, taxRegime, additional, coverage, rounding);
    }

    private static InvoiceRequest withMinimumConfirmed(InvoiceRequest request) {
        InvoiceMetadata metadata = new InvoiceMetadata("test-estimate", List.of(), false,
                "PENINSULA", "2.0TD", 1001, 8741, "Península", null, null,
                Map.of("minimumIeeEligibilityConfirmed", "true"));
        return new InvoiceRequest(request.billingPeriod(), request.consumptionRecords(),
                request.pricesPerKwh(), request.powerTariff(), request.meterRentalPerDay(),
                request.meterRentalTaxTreatment(), request.taxRegime(), request.additionalCharges(),
                request.coveragePolicy(), request.roundingPolicy(), metadata);
    }

    private static void assertRejected(Runnable action) {
        try {
            action.run();
            throw new AssertionError("se esperaba rechazar la cobertura incompleta");
        } catch (InvoiceCalculationException expected) {
            if (!expected.getMessage().contains("lecturas")) {
                throw expected;
            }
        }
    }

    private static void assertDecimal(String expected, BigDecimal actual, String label) {
        if (new BigDecimal(expected).compareTo(actual) != 0) {
            throw new AssertionError(label + ": esperado " + expected + ", obtenido " + actual);
        }
    }

    private static void assertEquals(long expected, long actual, String label) {
        if (expected != actual) {
            throw new AssertionError(label + ": esperado " + expected + ", obtenido " + actual);
        }
    }
}

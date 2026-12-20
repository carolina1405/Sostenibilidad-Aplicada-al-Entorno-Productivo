package service;

import model.AdditionalCharge;
import model.BillingPeriod;
import model.ConsumptionRecord;
import model.CoveragePolicy;
import model.HourlyRecord;
import model.InvoiceLineItem;
import model.InvoiceRequest;
import model.InvoiceResult;
import model.InvoiceSummary;
import model.PowerPeriod;
import model.PowerTariff;
import model.RoundingPolicy;
import model.TaxRegime;
import model.TaxTreatment;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public final class InvoiceCalculator {
    private static final ZoneId SPANISH_ZONE = ZoneId.of("Europe/Madrid");
    private static final int MONEY_SCALE = 2;
    private static final int AVERAGE_SCALE = 8;
    private static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

    public InvoiceSummary calculate(List<ConsumptionRecord> consumptionRecords,
                                    Map<Instant, BigDecimal> prices,
                                    BigDecimal contractedPower,
                                    BigDecimal powerPrice,
                                    BigDecimal electricityTaxPercent,
                                    BigDecimal meterRentalPerDay,
                                    BigDecimal vatPercent) {
        if (consumptionRecords == null || consumptionRecords.isEmpty()) {
            throw new InvoiceCalculationException("no hay registros horarios de consumo.");
        }
        for (int i = 0; i < consumptionRecords.size(); i++) {
            ConsumptionRecord record = consumptionRecords.get(i);
            if (record == null || record.timestamp() == null) {
                throw new InvoiceCalculationException("el registro de consumo "
                        + (i + 1) + " no tiene una fecha-hora válida.");
            }
            requireNonNegative(record.consumption(), "el consumo del registro " + (i + 1));
        }
        requireNonNegative(contractedPower, "la potencia contratada");
        requireNonNegative(powerPrice, "el precio de potencia");
        requireNonNegative(electricityTaxPercent, "el impuesto eléctrico");
        requireNonNegative(meterRentalPerDay, "el alquiler diario del contador");
        requireNonNegative(vatPercent, "el IVA");

        BillingPeriod period;
        try {
            period = BillingPeriod.observed(consumptionRecords, SPANISH_ZONE);
        } catch (IllegalArgumentException e) {
            throw new InvoiceCalculationException(e.getMessage());
        }

        InvoiceRequest request = new InvoiceRequest(
                period,
                consumptionRecords,
                prices,
                PowerTariff.singlePeriod(contractedPower, powerPrice),
                meterRentalPerDay,
                TaxTreatment.vatOnly(),
                TaxRegime.simple(electricityTaxPercent, vatPercent),
                List.of(),
                CoveragePolicy.REPORT_INCOMPLETE,
                RoundingPolicy.ROUNDED_TAX_BASES);
        InvoiceResult result = calculate(request);
        BigDecimal average = result.weightedAverage().orElse(BigDecimal.ZERO);
        return new InvoiceSummary(result.billingPeriod().billableDays(), result.hourlyRecords(),
                result.totalConsumption(), result.energyCost(), average, result.powerCost(),
                result.electricityTax(), result.meterRental(), result.vat(), result.totalBill());
    }

    public InvoiceResult calculate(InvoiceRequest request) {
        validateRequest(request);
        BillingPeriod period = request.billingPeriod();
        List<ConsumptionRecord> orderedReadings = new ArrayList<>(request.consumptionRecords());
        orderedReadings.sort(Comparator.comparing(ConsumptionRecord::timestamp));

        List<HourlyRecord> records = new ArrayList<>(orderedReadings.size());
        Set<Instant> seenInstants = new HashSet<>();
        BigDecimal totalConsumption = BigDecimal.ZERO;
        BigDecimal rawEnergyCost = BigDecimal.ZERO;
        for (int i = 0; i < orderedReadings.size(); i++) {
            ConsumptionRecord reading = orderedReadings.get(i);
            Instant timestamp = reading.timestamp();
            if (!seenInstants.add(timestamp)) {
                throw new InvoiceCalculationException("fecha-hora duplicada en las lecturas: "
                        + timestamp.atZone(period.zone()) + ".");
            }
            if (timestamp.getEpochSecond() % 3600 != 0 || timestamp.getNano() != 0) {
                throw new InvoiceCalculationException("la lectura " + (i + 1)
                        + " no corresponde al inicio de una hora.");
            }
            if (timestamp.isBefore(period.startInclusive()) || !timestamp.isBefore(period.endExclusive())) {
                throw new InvoiceCalculationException("la lectura "
                        + timestamp.atZone(period.zone()) + " está fuera del periodo facturado.");
            }
            BigDecimal price = request.pricesPerKwh().get(timestamp);
            if (price == null) {
                throw new InvoiceCalculationException("ESIOS no proporcionó un precio PVPC para "
                        + timestamp.atZone(period.zone()) + ".");
            }
            records.add(new HourlyRecord(timestamp, reading.consumption(), price));
            totalConsumption = totalConsumption.add(reading.consumption());
            rawEnergyCost = rawEnergyCost.add(reading.consumption().multiply(price));
        }

        long days = period.billableDays();
        BigDecimal rawPowerCost = calculatePowerCost(request.powerTariff(), days);
        BigDecimal rawMeterRental = request.meterRentalPerDay().multiply(BigDecimal.valueOf(days));
        List<AdditionalCharge> additionalCharges = request.additionalCharges();

        BigDecimal energyLine = money(rawEnergyCost);
        List<InvoiceLineItem> powerLines = calculatePowerLines(request.powerTariff(), days);
        BigDecimal powerLine = sumAmounts(powerLines);
        BigDecimal meterLine = money(rawMeterRental);
        List<InvoiceLineItem> additionalLines = new ArrayList<>(additionalCharges.size());
        for (AdditionalCharge charge : additionalCharges) {
            additionalLines.add(new InvoiceLineItem(charge.code(), charge.description(),
                    charge.amount(), money(charge.amount())));
        }

        RoundingPolicy roundingPolicy = request.roundingPolicy();
        TaxRegime taxRegime = request.taxRegime();
        BigDecimal electricityTaxBase = BigDecimal.ZERO;
        if (taxRegime.energyTreatment().electricityTaxable()) {
            electricityTaxBase = electricityTaxBase.add(
                    taxBase(rawEnergyCost, energyLine, roundingPolicy));
        }
        if (taxRegime.powerTreatment().electricityTaxable()) {
            electricityTaxBase = electricityTaxBase.add(
                    taxBase(rawPowerCost, powerLine, roundingPolicy));
        }
        if (request.meterRentalTaxTreatment().electricityTaxable()) {
            electricityTaxBase = electricityTaxBase.add(
                    taxBase(rawMeterRental, meterLine, roundingPolicy));
        }
        for (int i = 0; i < additionalCharges.size(); i++) {
            if (additionalCharges.get(i).taxTreatment().electricityTaxable()) {
                AdditionalCharge charge = additionalCharges.get(i);
                electricityTaxBase = electricityTaxBase.add(
                        taxBase(charge.amount(), additionalLines.get(i).amount(), roundingPolicy));
            }
        }

        BigDecimal rawElectricityTax = electricityTaxBase
                .multiply(taxRegime.electricityTaxPercent().movePointLeft(2));
        Optional<BigDecimal> minimum = taxRegime.minimumElectricityTaxPerMWh();
        if (minimum.isPresent()) {
            BigDecimal minimumTax = totalConsumption.movePointLeft(3).multiply(minimum.get());
            rawElectricityTax = rawElectricityTax.max(minimumTax);
        }
        BigDecimal electricityTaxLine = money(rawElectricityTax);

        BigDecimal vatBase = BigDecimal.ZERO;
        if (taxRegime.energyTreatment().vatTaxable()) {
            vatBase = vatBase.add(taxBase(rawEnergyCost, energyLine, roundingPolicy));
        }
        if (taxRegime.powerTreatment().vatTaxable()) {
            vatBase = vatBase.add(taxBase(rawPowerCost, powerLine, roundingPolicy));
        }
        if (request.meterRentalTaxTreatment().vatTaxable()) {
            vatBase = vatBase.add(taxBase(rawMeterRental, meterLine, roundingPolicy));
        }
        for (int i = 0; i < additionalCharges.size(); i++) {
            if (additionalCharges.get(i).taxTreatment().vatTaxable()) {
                AdditionalCharge charge = additionalCharges.get(i);
                vatBase = vatBase.add(taxBase(
                        charge.amount(), additionalLines.get(i).amount(), roundingPolicy));
            }
        }
        if (request.taxRegime().electricityTaxSubjectToVat()) {
            vatBase = vatBase.add(taxBase(rawElectricityTax, electricityTaxLine, roundingPolicy));
        }
        BigDecimal rawVat = vatBase.multiply(taxRegime.vatPercent().movePointLeft(2));
        BigDecimal vatLine = money(rawVat);

        List<InvoiceLineItem> lines = new ArrayList<>();
        lines.add(new InvoiceLineItem("ENERGY", "Término de energía", rawEnergyCost, energyLine));
        lines.addAll(powerLines);
        lines.add(new InvoiceLineItem("ELECTRICITY_TAX",
                "Impuesto eléctrico (" + formatCompact(taxRegime.electricityTaxPercent()) + "%)",
                rawElectricityTax, electricityTaxLine));
        lines.add(new InvoiceLineItem("METER_RENTAL",
                "Alquiler del contador (" + formatCompact(request.meterRentalPerDay()) + " €/día)",
                rawMeterRental, meterLine));
        lines.addAll(additionalLines);
        lines.add(new InvoiceLineItem("VAT",
                request.metadata().indirectTaxName() + " ("
                        + formatCompact(taxRegime.vatPercent()) + "%)", rawVat, vatLine));

        BigDecimal totalBill = lines.stream()
                .map(InvoiceLineItem::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        Optional<BigDecimal> weightedAverage = totalConsumption.signum() == 0
                ? Optional.empty()
                : Optional.of(rawEnergyCost.divide(totalConsumption, AVERAGE_SCALE, ROUNDING));

        long expectedReadings = period.expectedHourlyReadings();
        long missingReadings = expectedReadings - records.size();
        if (missingReadings < 0) {
            throw new InvoiceCalculationException("hay más lecturas que horas en el periodo facturado.");
        }
        if (missingReadings > 0 && request.coveragePolicy() == CoveragePolicy.REQUIRE_COMPLETE) {
            throw new InvoiceCalculationException("faltan " + missingReadings
                    + " lecturas horarias para cubrir el periodo facturado.");
        }
        List<String> warnings = new ArrayList<>();
        if (missingReadings > 0) {
            warnings.add("Cobertura incompleta: faltan " + missingReadings
                    + " horas sin lectura; no se han estimado como consumo cero.");
            warnings.add("El término de energía incluye solo las lecturas presentes y puede "
                    + "infravalorar el periodo facturado.");
        }
        if (minimum.isEmpty() && !request.metadata().minimumTaxApplicability()
                .equalsIgnoreCase("NOT_APPLICABLE")) {
            warnings.add("No se configuró un mínimo del impuesto eléctrico; confirme si aplica "
                    + "al suministro y periodo.");
        } else if (!Boolean.parseBoolean(request.metadata().inputs()
                .getOrDefault("minimumIeeEligibilityConfirmed", "false"))) {
            warnings.add("Se aplicó un mínimo del impuesto eléctrico sin confirmación documentada "
                    + "de su elegibilidad.");
        }
        if (!request.metadata().rulesVerified()) {
            warnings.add("La regla " + request.metadata().rulesVersion()
                    + " no está verificada con fuentes oficiales; el cálculo es ilustrativo.");
        }

        return new InvoiceResult(period, records, totalConsumption, rawEnergyCost, energyLine,
                weightedAverage, powerLine, electricityTaxBase, electricityTaxLine,
                meterLine, vatBase, vatLine, additionalLines, lines, money(totalBill),
                expectedReadings, records.size(), warnings, roundingPolicy, request.metadata());
    }

    private static void validateRequest(InvoiceRequest request) {
        if (request == null) {
            throw new InvoiceCalculationException("la solicitud de cálculo no puede ser nula.");
        }
        if (request.metadata() != null
                && request.metadata().calculationMode().equalsIgnoreCase("real")
                && !request.metadata().realVerified()) {
            throw new InvoiceCalculationException("el cálculo real requiere reglas verificadas "
                    + "y fuentes estructuradas completas.");
        }
        if (request.billingPeriod() == null) {
            throw new InvoiceCalculationException("el periodo facturado no puede ser nulo.");
        }
        if (request.consumptionRecords() == null || request.consumptionRecords().isEmpty()) {
            throw new InvoiceCalculationException("no hay registros horarios de consumo.");
        }
        if (request.pricesPerKwh() == null) {
            throw new InvoiceCalculationException("no se proporcionó la lista de precios PVPC.");
        }
        if (request.powerTariff() == null || request.powerTariff().contractedKw() == null
                || request.powerTariff().eurPerKwDay() == null
                || request.powerTariff().contractedKw().isEmpty()
                || !request.powerTariff().contractedKw().keySet()
                .equals(request.powerTariff().eurPerKwDay().keySet())) {
            throw new InvoiceCalculationException(
                    "potencias contratadas y tarifas diarias deben definir los mismos tramos.");
        }
        for (Map.Entry<PowerPeriod, BigDecimal> entry : request.powerTariff().contractedKw().entrySet()) {
            requireNonNegative(entry.getValue(), "la potencia contratada " + entry.getKey());
            requireNonNegative(request.powerTariff().eurPerKwDay().get(entry.getKey()),
                    "la tarifa de potencia " + entry.getKey());
        }
        requireNonNegative(request.meterRentalPerDay(), "el alquiler diario del contador");
        if (request.meterRentalTaxTreatment() == null) {
            throw new InvoiceCalculationException("el tratamiento fiscal del contador es obligatorio.");
        }
        TaxRegime taxRegime = request.taxRegime();
        if (taxRegime == null || taxRegime.minimumElectricityTaxPerMWh() == null
                || taxRegime.energyTreatment() == null || taxRegime.powerTreatment() == null) {
            throw new InvoiceCalculationException("el régimen fiscal no está completo.");
        }
        boolean minimumConfirmed = Boolean.parseBoolean(request.metadata().inputs()
                .getOrDefault("minimumIeeEligibilityConfirmed", "false"));
        if (taxRegime.minimumElectricityTaxPerMWh().isPresent() && !minimumConfirmed) {
            throw new InvoiceCalculationException("el mínimo del impuesto eléctrico requiere "
                    + "confirmación explícita de aplicabilidad.");
        }
        if (request.metadata().calculationMode().equalsIgnoreCase("real")) {
            if (request.metadata().minimumTaxApplicability().equalsIgnoreCase("CONDITIONAL")
                    && !minimumConfirmed) {
                throw new InvoiceCalculationException("el modo real requiere confirmar la "
                        + "aplicabilidad condicional del mínimo IEE.");
            }
            if (request.metadata().minimumTaxApplicability().equalsIgnoreCase("NOT_APPLICABLE")
                    && taxRegime.minimumElectricityTaxPerMWh().isPresent()) {
                throw new InvoiceCalculationException("la regla fiscal indica que el mínimo IEE no aplica.");
            }
        }
        requireNonNegative(taxRegime.electricityTaxPercent(), "el impuesto eléctrico");
        requireNonNegative(taxRegime.vatPercent(), "el IVA");
        taxRegime.minimumElectricityTaxPerMWh().ifPresent(value ->
                requireNonNegative(value, "el mínimo del impuesto eléctrico"));
        if (request.additionalCharges() == null) {
            throw new InvoiceCalculationException("la lista de cargos adicionales no puede ser nula.");
        }
        for (int i = 0; i < request.additionalCharges().size(); i++) {
            AdditionalCharge charge = request.additionalCharges().get(i);
            if (charge == null || charge.code() == null || charge.description() == null
                    || charge.taxTreatment() == null) {
                throw new InvoiceCalculationException("el cargo adicional "
                        + (i + 1) + " no está completo.");
            }
            if (charge.amount() == null) {
                throw new InvoiceCalculationException("el importe del cargo adicional "
                        + (i + 1) + " no puede ser nulo.");
            }
        }
        if (request.coveragePolicy() == null || request.roundingPolicy() == null) {
            throw new InvoiceCalculationException("la política de cobertura y redondeo es obligatoria.");
        }
        if (request.metadata() == null) {
            throw new InvoiceCalculationException("los metadatos de trazabilidad no pueden ser nulos.");
        }
        for (int i = 0; i < request.consumptionRecords().size(); i++) {
            ConsumptionRecord record = request.consumptionRecords().get(i);
            if (record == null || record.timestamp() == null) {
                throw new InvoiceCalculationException("el registro de consumo "
                        + (i + 1) + " no tiene una fecha-hora válida.");
            }
            requireNonNegative(record.consumption(), "el consumo del registro " + (i + 1));
        }
    }

    private static BigDecimal calculatePowerCost(PowerTariff tariff, long days) {
        BigDecimal cost = BigDecimal.ZERO;
        for (PowerPeriod period : tariff.contractedKw().keySet()) {
            cost = cost.add(tariff.contractedKw().get(period)
                    .multiply(tariff.eurPerKwDay().get(period))
                    .multiply(BigDecimal.valueOf(days)));
        }
        return cost;
    }

    private static List<InvoiceLineItem> calculatePowerLines(PowerTariff tariff, long days) {
        List<InvoiceLineItem> lines = new ArrayList<>();
        for (Map.Entry<PowerPeriod, BigDecimal> entry : tariff.contractedKw().entrySet()) {
            PowerPeriod powerPeriod = entry.getKey();
            BigDecimal rawAmount = entry.getValue()
                    .multiply(tariff.eurPerKwDay().get(powerPeriod))
                    .multiply(BigDecimal.valueOf(days));
            String description = powerPeriod == PowerPeriod.SINGLE
                    ? "Término de potencia (" + formatCompact(tariff.eurPerKwDay().get(powerPeriod))
                    + " €/kW/día)"
                    : "Término de potencia " + powerPeriod + " ("
                    + formatCompact(tariff.eurPerKwDay().get(powerPeriod)) + " €/kW/día)";
            lines.add(new InvoiceLineItem("POWER_" + powerPeriod, description,
                    rawAmount, money(rawAmount)));
        }
        return lines;
    }

    private static BigDecimal sumAmounts(List<InvoiceLineItem> lines) {
        return lines.stream().map(InvoiceLineItem::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal taxBase(BigDecimal raw, BigDecimal rounded, RoundingPolicy policy) {
        return policy == RoundingPolicy.ROUNDED_TAX_BASES ? rounded : raw;
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(MONEY_SCALE, ROUNDING);
    }

    private static String formatCompact(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString().replace('.', ',');
    }

    private static void requireNonNegative(BigDecimal value, String description) {
        if (value == null) {
            throw new InvoiceCalculationException(description + " no puede ser nulo.");
        }
        if (value.signum() < 0) {
            throw new InvoiceCalculationException(description + " no puede ser negativo.");
        }
    }
}

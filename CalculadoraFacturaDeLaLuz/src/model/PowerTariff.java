package model;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

public record PowerTariff(
        Map<PowerPeriod, BigDecimal> contractedKw,
        Map<PowerPeriod, BigDecimal> eurPerKwDay) {

    public PowerTariff {
        contractedKw = immutableCopy(contractedKw);
        eurPerKwDay = immutableCopy(eurPerKwDay);
    }

    public static PowerTariff singlePeriod(BigDecimal contractedKw, BigDecimal eurPerKwDay) {
        return new PowerTariff(
                Map.of(PowerPeriod.SINGLE, contractedKw),
                Map.of(PowerPeriod.SINGLE, eurPerKwDay));
    }

    private static Map<PowerPeriod, BigDecimal> immutableCopy(Map<PowerPeriod, BigDecimal> values) {
        if (values == null) {
            return null;
        }
        EnumMap<PowerPeriod, BigDecimal> copy = new EnumMap<>(PowerPeriod.class);
        copy.putAll(values);
        return Collections.unmodifiableMap(copy);
    }
}

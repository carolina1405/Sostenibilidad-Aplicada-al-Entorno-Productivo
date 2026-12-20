package test;

import parser.CsvConsumptionParser;
import parser.CsvValidationException;

import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.math.BigDecimal;
import java.util.List;

public class CsvConsumptionParserTest {
    public static void main(String[] args) throws IOException {
        Path file = Files.createTempFile("consumo-", ".csv");
        try {
            Files.write(file, List.of(
                    "\uFEFFfecha-hora;consumo_kWh",
                    "2026-08-10T10:00:00+02:00 ; 0,555",
                    "2026-08-10T12:00:00+02:00 0.755",
                    "2026-08-10T14:00:00+02:00,0,875"),
                    StandardCharsets.UTF_8);
            try {
                List<model.ConsumptionRecord> records =
                        new CsvConsumptionParser().parse(file, YearMonth.of(2026, 8));
                if (records.size() != 3
                        || records.get(2).consumption().compareTo(new BigDecimal("0.875")) != 0) {
                    throw new AssertionError("no se interpretó correctamente la coma decimal "
                            + "con separador coma");
                }
            } catch (CsvValidationException e) {
                throw new AssertionError("se esperaba admitir punto y coma y espacios", e);
            }

            Files.write(file, List.of(
                    "fecha-hora;consumo_kWh",
                    "2026-08-10T10:00:00+02:00;-1"),
                    StandardCharsets.UTF_8);
            try {
                new CsvConsumptionParser().parse(file, YearMonth.of(2026, 8));
                throw new AssertionError("se esperaba rechazar consumo negativo");
            } catch (CsvValidationException expected) {
                if (!expected.getMessage().contains("negativo")) {
                    throw expected;
                }
            }

            Files.write(file, List.of(
                    "fecha-hora;consumo_kWh",
                    "2026-01-01T00:00:00+01:00;0.100"),
                    StandardCharsets.UTF_8);
            try {
                new CsvConsumptionParser().parse(file, YearMonth.of(2026, 8));
                throw new AssertionError("debe rechazar lecturas de otro mes");
            } catch (CsvValidationException expected) {
                if (!expected.getMessage().contains("2026-08-01")
                        || !expected.getMessage().contains("año y mes")) {
                    throw expected;
                }
            }

            Files.write(file, List.of(
                    "fecha-hora;consumo_kWh",
                    "2026-10-25T02:00:00+02:00;0.100",
                    "2026-10-25T02:00:00+01:00;0.200"),
                    StandardCharsets.UTF_8);
            List<model.ConsumptionRecord> autumnHours =
                    new CsvConsumptionParser().parse(file, YearMonth.of(2026, 10));
            if (autumnHours.size() != 2
                    || autumnHours.get(0).timestamp().equals(autumnHours.get(1).timestamp())) {
                throw new AssertionError("las dos horas locales repetidas del cambio otoñal "
                        + "deben conservar instantes distintos");
            }

            Files.write(file, List.of(
                    "consumo_kWh,fecha-hora",
                    "0,555,2026-08-10T10:00:00+02:00"),
                    StandardCharsets.UTF_8);
            List<model.ConsumptionRecord> reversedColumns =
                    new CsvConsumptionParser().parse(file, YearMonth.of(2026, 8));
            if (reversedColumns.size() != 1
                    || reversedColumns.get(0).consumption().compareTo(new BigDecimal("0.555")) != 0) {
                throw new AssertionError("debe reconocer cabeceras comunes y coma decimal "
                        + "con las columnas invertidas");
            }

            Files.write(file, List.of(
                    "fecha-hora;consumo_kWh",
                    "2026-08-10T10:15:00+02:00;0.100"),
                    StandardCharsets.UTF_8);
            try {
                new CsvConsumptionParser().parse(file, YearMonth.of(2026, 8));
                throw new AssertionError("los datos cuarto-horarios deben rechazarse explícitamente");
            } catch (CsvValidationException expected) {
                if (!expected.getMessage().contains("cuarto-horarios")) {
                    throw expected;
                }
            }

            Files.write(file, List.of(
                    "fecha-hora;consumo_kWh",
                    "2026-10-25T02:00:00+02:00;0.100",
                    "2026-10-25T00:00:00Z;0.200"),
                    StandardCharsets.UTF_8);
            try {
                new CsvConsumptionParser().parse(file, YearMonth.of(2026, 10));
                throw new AssertionError("se esperaba rechazar el mismo instante repetido");
            } catch (CsvValidationException expected) {
                if (!expected.getMessage().contains("duplicada")) {
                    throw expected;
                }
            }
            System.out.println("CsvConsumptionParserTest: OK");
        } finally {
            Files.deleteIfExists(file);
        }
    }
}

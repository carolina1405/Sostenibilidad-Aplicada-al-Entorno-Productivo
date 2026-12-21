package test;

import config.RuleCatalog;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

public class MainNonInteractiveTest {
    public static void main(String[] args) throws IOException {
        Path csv = Files.createTempFile("pvpc-cli-", ".csv");
        Path auditRoot = Files.createTempDirectory("pvpc-audit-");
        Path auditDirectory = auditRoot.resolve("nested").resolve("reports");
        Path json = auditDirectory.resolve("auditoria-factura.json");
        Path csvAudit = auditDirectory.resolve("auditoria-factura.csv");
        try {
            Files.writeString(csv,
                    "timestamp,consumption_kWh\n2026-08-10T10:00:00+02:00,0,500\n",
                    StandardCharsets.UTF_8);
            String[] options = {
                    "--mode", "estimate",
                    "--file", csv.toString(),
                    "--start-date", "2026-08-10",
                    "--end-date", "2026-08-10",
                    "--power-p1", "3.45",
                    "--power-p2", "3.45",
                    "--esios-geo-id", "777",
                    "--esios-zone", "Zona de prueba",
                    "--confirm-unverified-rules",
                    "--audit-json", auditDirectory.toString(),
                    "--audit-csv", auditDirectory.toString()
            };
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            PrintStream originalOut = System.out;
            try {
                System.setOut(new PrintStream(output, true, StandardCharsets.UTF_8));
                MainTestHarness.runNonInteractive(options,
                        (start, end) -> Map.of(start, new BigDecimal("0.20")));
            } finally {
                System.setOut(originalOut);
            }
            String report = output.toString(StandardCharsets.UTF_8);
            String audit = Files.readString(json, StandardCharsets.UTF_8);
            String auditTable = Files.readString(csvAudit, StandardCharsets.UTF_8);
            if (!report.contains("geo_id 777") || !report.contains("Zona de prueba")) {
                throw new AssertionError("la salida debe mostrar el geo y zona configurados");
            }
            if (!audit.contains("\"geoId\": 777")
                    || !audit.contains("\"importeBrutoEur\"")
                    || !audit.contains("\"importeRedondeadoEur\"")
                    || !audit.contains("\"horasEsperadas\": 24")
                    || !audit.contains("\"lecturasRegistradas\": 1")) {
                throw new AssertionError("la auditoría JSON debe conservar entradas, importes y cobertura");
            }
            if (!auditTable.contains("\"hora\";")) {
                throw new AssertionError("la auditoría CSV debe incluir precios horarios utilizados");
            }
            if (audit.contains("ESIOS_API_TOKEN")) {
                throw new AssertionError("la auditoría no debe exponer el token");
            }
            ByteArrayOutputStream repeatedOutput = new ByteArrayOutputStream();
            try {
                System.setOut(new PrintStream(repeatedOutput, true, StandardCharsets.UTF_8));
                MainTestHarness.runNonInteractive(options,
                        (start, end) -> Map.of(start, new BigDecimal("0.20")));
            } finally {
                System.setOut(originalOut);
            }
            Path numberedJson = auditDirectory.resolve("auditoria-factura (1).json");
            Path numberedCsv = auditDirectory.resolve("auditoria-factura (1).csv");
            if (!Files.isRegularFile(numberedJson) || !Files.isRegularFile(numberedCsv)
                    || !Files.readString(json, StandardCharsets.UTF_8).equals(audit)
                    || !Files.readString(csvAudit, StandardCharsets.UTF_8).equals(auditTable)) {
                throw new AssertionError("las auditorías existentes deben conservarse y generar nombres numerados");
            }
            String[] canaryEstimate = {
                    "--mode", "estimate",
                    "--territory", "CANARY_ISLANDS",
                    "--file", csv.toString(),
                    "--start-date", "2026-08-10",
                    "--end-date", "2026-08-10",
                    "--power-p1", "3.45",
                    "--power-p2", "3.45",
                    "--confirm-unverified-rules"
            };
            ByteArrayOutputStream canaryOutput = new ByteArrayOutputStream();
            try {
                System.setOut(new PrintStream(canaryOutput, true, StandardCharsets.UTF_8));
                MainTestHarness.runNonInteractive(canaryEstimate,
                        (start, end) -> Map.of(start, new BigDecimal("0.20")));
            } finally {
                System.setOut(originalOut);
            }
            if (!canaryOutput.toString(StandardCharsets.UTF_8).contains("geo_id 8742")
                    || !canaryOutput.toString(StandardCharsets.UTF_8).contains("Canarias")) {
                throw new AssertionError("la estimación debe usar el geoId ESIOS de Canarias");
            }
            String[] unconfirmedMinimum = {
                    "--mode", "estimate",
                    "--file", csv.toString(),
                    "--start-date", "2026-08-10",
                    "--end-date", "2026-08-10",
                    "--power-p1", "3.45",
                    "--power-p2", "3.45",
                    "--confirm-unverified-rules",
                    "--iee-minimum-eur-mwh", "1"
            };
            try {
                MainTestHarness.runNonInteractive(unconfirmedMinimum,
                        (start, end) -> Map.of(start, new BigDecimal("0.20")));
                throw new AssertionError("el mínimo IEE manual debe exigir confirmación");
            } catch (config.RuleConfigurationException expected) {
                if (!expected.getMessage().contains("confirm-iee-minimum-applicability")) {
                    throw expected;
                }
            }
            String[] realWithExampleRules = {
                    "--mode", "real",
                    "--rules", RuleCatalog.EXAMPLE_PATH.toString(),
                    "--file", csv.toString(),
                    "--start-date", "2026-08-10",
                    "--end-date", "2026-08-10"
            };
            try {
                MainTestHarness.runNonInteractive(realWithExampleRules,
                        (start, end) -> Map.of(start, new BigDecimal("0.20")));
                throw new AssertionError("el modo real no debe aceptar reglas de ejemplo");
            } catch (config.RuleConfigurationException expected) {
                if (!expected.getMessage().contains("cálculo real bloqueado")) {
                    throw expected;
                }
            }
            String[] crossingRuleBoundary = {
                    "--mode", "estimate",
                    "--file", csv.toString(),
                    "--start-date", "2026-12-31",
                    "--end-date", "2027-01-01"
            };
            try {
                MainTestHarness.runNonInteractive(crossingRuleBoundary,
                        (start, end) -> Map.of(start, new BigDecimal("0.20")));
                throw new AssertionError("debe rechazarse explícitamente un cruce de vigencia");
            } catch (config.RuleConfigurationException expected) {
                if (!expected.getMessage().contains("atraviesa un cambio de vigencia")) {
                    throw expected;
                }
            }
            System.out.println("MainNonInteractiveTest: OK");
        } finally {
            Files.deleteIfExists(csv);
            Files.deleteIfExists(json);
            Files.deleteIfExists(csvAudit);
            Files.deleteIfExists(auditDirectory.resolve("auditoria-factura (1).json"));
            Files.deleteIfExists(auditDirectory.resolve("auditoria-factura (1).csv"));
            Files.deleteIfExists(auditDirectory);
            Files.deleteIfExists(auditDirectory.getParent());
            Files.deleteIfExists(auditRoot);
        }
    }
}

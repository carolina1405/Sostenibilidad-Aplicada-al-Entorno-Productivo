package test;

import parser.CsvValidationException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Scanner;

public class MainConsoleAdvancedTest {
    public static void main(String[] args) throws IOException {
        Path csv = Files.createTempFile("consumo-avanzado-", ".csv");
        Path auditRoot = Files.createTempDirectory("auditoria-avanzada-");
        Path auditDirectory = auditRoot.resolve("nested").resolve("reports");
        try {
            Files.writeString(csv,
                    "fecha-hora;consumo_kWh\n2026-08-10T10:00:00+02:00;0,500\n",
                    StandardCharsets.UTF_8);
            String input = String.join("\n",
                    "2", "2026", "8", "1", "s", "1", "2", csv.toString(),
                    "s", "3", "0.10", "n", "s", "2", "",
                    "5.1127", "0.027", "21",
                    "s", "100",
                    "s", "s", "s", "s", "n", "s", "s",
                    "s", "Cargo de prueba", "0.50", "s", "s", "n",
                    "1", "1", auditDirectory.toString(), auditDirectory.toString());

            String report = runConsole(input);
            assertContains(report, "Término de potencia P1");
            assertContains(report, "Término de potencia P3");
            assertContains(report, "Término de potencia P3 (0,00198746 €/kW/día)");
            assertContains(report, "Cargo de prueba");
            assertContains(report, "Base impuesto eléctrico");
            assertContains(report, "Cobertura incompleta");
            assertContains(report, "Cada respuesta vacía omite solo ese formato");
            assertContains(report, "Indica solo el directorio, no el nombre del archivo");
            assertContains(report, "Directorio para guardar el informe JSON (Intro omite solo JSON):");
            assertContains(report, "Directorio para guardar el informe CSV (Intro omite solo CSV):");
            assertContains(report, "Informe JSON guardado en:");
            Path jsonAudit = auditDirectory.resolve("auditoria-factura.json");
            Path csvAudit = auditDirectory.resolve("auditoria-factura.csv");
            if (!Files.isRegularFile(jsonAudit) || !Files.isRegularFile(csvAudit)) {
                throw new AssertionError("debe crear carpetas intermedias e informes con nombres predeterminados");
            }
            String json = Files.readString(jsonAudit, StandardCharsets.UTF_8);
            assertContains(json, "\"desglose\"");
            assertContains(json, "\"totalEur\"");
            assertContains(json, "\"preciosHorariosUsados\"");
            assertContains(json, "\"importeBrutoEur\"");
            assertContains(json, "\"entradas\"");
            if (json.contains("ESIOS_API_TOKEN")) {
                throw new AssertionError("la auditoría no debe incluir el token ESIOS");
            }
            String csvReport = Files.readString(csvAudit, StandardCharsets.UTF_8);
            assertContains(csvReport, "seccion;campo;valor;importe_bruto_eur;importe_redondeado_eur");
            assertContains(csvReport, "\"hora\";");
            assertContains(csvReport, "\"total\"");

            String simpleInput = String.join("\n",
                    "2", "2026", "8", "1", "s", "1", "1", csv.toString(),
                    "3.45", "3.45", "", "", "", "", "", "", "");
            String simpleReport = runConsole(simpleInput);
            assertContains(simpleReport, "Término de potencia P1 (0,0759025 €/kW/día)");
            assertContains(simpleReport, "Impuesto eléctrico (5,11269632%)");
            assertContains(simpleReport, "1) Península");
            assertContains(simpleReport, "2) Canarias");
            assertContains(simpleReport, "3) Baleares");
            assertContains(simpleReport, "4) Ceuta");
            assertContains(simpleReport, "5) Melilla");
            String canaryInput = String.join("\n",
                    "2", "2026", "8", "2", "s", "1", "1", csv.toString(),
                    "3.45", "3.45", "", "", "", "", "", "", "");
            String canaryReport = runConsole(canaryInput);
            assertContains(canaryReport, "geo_id 8742");
            assertContains(canaryReport, "IGIC");
            String realModeFallbackInput = "1\ns\n" + simpleInput.substring(simpleInput.indexOf('\n') + 1);
            String estimateReport = runConsole(realModeFallbackInput);
            assertContains(estimateReport, "El catálogo real no contiene reglas verificadas");
            assertContains(estimateReport, "ESTIMACIÓN PVPC - NO VERIFICADA");
            try {
                runConsole("");
                throw new AssertionError("la consola debe informar cuando no hay más entrada");
            } catch (CsvValidationException expected) {
                assertContains(expected.getMessage(), "la entrada finalizó");
            }
            System.out.println("MainConsoleAdvancedTest: OK");
        } finally {
            Files.deleteIfExists(csv);
            Files.deleteIfExists(auditDirectory.resolve("auditoria-factura.json"));
            Files.deleteIfExists(auditDirectory.resolve("auditoria-factura.csv"));
            Files.deleteIfExists(auditDirectory);
            Files.deleteIfExists(auditDirectory.getParent());
            Files.deleteIfExists(auditRoot);
        }
    }

    private static String runConsole(String input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        PrintStream originalOut = System.out;
        try {
            System.setOut(new PrintStream(output, true, StandardCharsets.UTF_8));
            try (Scanner scanner = new Scanner(input)) {
                MainTestHarness.runCalculator(scanner,
                        (start, end) -> java.util.Map.of(start, new BigDecimal("0.20")));
            }
        } finally {
            System.setOut(originalOut);
        }
        return output.toString(StandardCharsets.UTF_8);
    }

    private static void assertContains(String report, String expected) {
        if (!report.contains(expected)) {
            throw new AssertionError("el informe no contiene: " + expected);
        }
    }
}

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
        try {
            Files.writeString(csv,
                    "fecha-hora;consumo_kWh\n2026-08-10T10:00:00+02:00;0,500\n",
                    StandardCharsets.UTF_8);
            String input = String.join("\n",
                    "2026", "8", "1", "2", csv.toString(),
                    "s", "3", "0.10", "n", "s", "2", "0.20",
                    "5.1127", "0.027", "21",
                    "s", "100",
                    "s", "s", "s", "s", "n", "s", "s",
                    "s", "Cargo de prueba", "0.50", "s", "s", "n",
                    "1", "1", "");

            String report = runConsole(input);
            assertContains(report, "Término de potencia P1");
            assertContains(report, "Término de potencia P3");
            assertContains(report, "Cargo de prueba");
            assertContains(report, "Base impuesto eléctrico");
            assertContains(report, "Cobertura incompleta");

            String simpleInput = String.join("\n",
                    "2026", "8", "1", "1", csv.toString(),
                    "3.45", "", "", "", "", "");
            String simpleReport = runConsole(simpleInput);
            assertContains(simpleReport, "Término de potencia (0,078 €/kW/día)");
            assertContains(simpleReport, "Impuesto eléctrico (5,1127%)");
            System.out.println("MainConsoleAdvancedTest: OK");
        } finally {
            Files.deleteIfExists(csv);
        }
    }

    private static String runConsole(String input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        PrintStream originalOut = System.out;
        try {
            System.setOut(new PrintStream(output, true, StandardCharsets.UTF_8));
            try (Scanner scanner = new Scanner(input)) {
                Main.runCalculator(scanner,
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

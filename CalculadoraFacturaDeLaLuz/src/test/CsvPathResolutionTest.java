package test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import parser.CsvConsumptionParser;

public class CsvPathResolutionTest {
    public static void main(String[] args) throws IOException {
        Path directory = Files.createTempDirectory("csv-ruta-");
        try {
            Path csv = directory.resolve("documento.csv");
            Files.writeString(csv, "fecha-hora;consumo_kWh");

            String base = directory.resolve("documento").toString();
            Path resolvedFromBase = CsvConsumptionParser.resolveCsvPath(base);
            assertSame(csv, resolvedFromBase, "base sin extensión");

            String withExtension = csv.toString();
            Path resolvedWithExtension = CsvConsumptionParser.resolveCsvPath(withExtension);
            assertSame(csv, resolvedWithExtension, "ruta con .csv");

            Path upperCase = CsvConsumptionParser.resolveCsvPath(csv.toString().replace(".csv", ".CSV"));
            if (!upperCase.toString().endsWith(".CSV")
                    || upperCase.toString().endsWith(".CSV.csv")) {
                throw new AssertionError("una extensión .CSV no debe duplicarse");
            }
            System.out.println("CsvPathResolutionTest: OK");
        } finally {
            for (java.nio.file.Path file : Files.list(directory).toList()) {
                Files.deleteIfExists(file);
            }
            Files.deleteIfExists(directory);
        }
    }

    private static void assertSame(Path expected, Path actual, String label) {
        if (!expected.equals(actual)) {
            throw new AssertionError(label + ": esperado " + expected + ", obtenido " + actual);
        }
    }
}

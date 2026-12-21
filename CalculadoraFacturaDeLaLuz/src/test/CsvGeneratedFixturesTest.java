package test;

import parser.CsvConsumptionParser;
import parser.CsvValidationException;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.List;

public class CsvGeneratedFixturesTest {
    private static final YearMonth AUGUST_2026 = YearMonth.of(2026, 8);

    public static void main(String[] args) throws IOException {
        Path temporaryDirectory = Files.createTempDirectory("csv-fixtures-");
        Path outputDirectory = temporaryDirectory.resolve("ejemplos");
        try {
            runGenerator(outputDirectory);
            CsvConsumptionParser parser = new CsvConsumptionParser();
            for (String filename : List.of(
                    "agosto_2026.csv",
                    "caso_mes_completo.csv",
                    "caso_mes_incompleto.csv",
                    "caso_huecos_entre_horas.csv",
                    "caso_huecos_entre_dias.csv",
                    "caso_un_registro.csv",
                    "caso_formatos_compatibles.csv",
                    "caso_columnas_invertidas.csv")) {
                if (parser.parse(outputDirectory.resolve(filename), AUGUST_2026).isEmpty()) {
                    throw new AssertionError(filename + " debería contener lecturas válidas");
                }
            }
            int springHours = parser.parse(outputDirectory.resolve("caso_dst_primavera_2026.csv"),
                    YearMonth.of(2026, 3)).size();
            int autumnHours = parser.parse(outputDirectory.resolve("caso_dst_otono_2026.csv"),
                    YearMonth.of(2026, 10)).size();
            if (springHours != 23 || autumnHours != 25) {
                throw new AssertionError("los fixtures DST deben tener 23 y 25 registros; obtenidos "
                        + springHours + " y " + autumnHours);
            }

            for (String filename : List.of(
                    "caso_error_archivo_vacio.csv",
                    "caso_error_sin_registros.csv",
                    "caso_error_solo_comentarios.csv",
                    "caso_error_cabecera.csv",
                    "caso_error_sin_delimitador.csv",
                    "caso_error_fecha_invalida.csv",
                    "caso_error_sin_zona.csv",
                    "caso_error_cuarto_horario.csv",
                    "caso_error_consumo_no_numerico.csv",
                    "caso_error_consumo_vacio.csv",
                    "caso_error_consumo_negativo.csv",
                    "caso_error_fuera_periodo.csv",
                    "caso_error_fecha_duplicada.csv",
                    "caso_error_instante_duplicado_offsets.csv")) {
                parseMustFail(parser, outputDirectory.resolve(filename));
            }
            System.out.println("CsvGeneratedFixturesTest: OK");
        } finally {
            if (Files.exists(outputDirectory)) {
                try (var files = Files.list(outputDirectory)) {
                    for (Path file : files.toList()) {
                        Files.deleteIfExists(file);
                    }
                }
                Files.deleteIfExists(outputDirectory);
            }
            Files.deleteIfExists(temporaryDirectory);
        }
    }

    private static void runGenerator(Path outputDirectory) throws IOException {
        try {
            Class<?> generatorClass = Class.forName("GeneradorCSV");
            Method main = generatorClass.getMethod("main", String[].class);
            main.invoke(null, (Object) new String[]{outputDirectory.toString()});
        } catch (ClassNotFoundException | NoSuchMethodException | IllegalAccessException e) {
            throw new IOException("No se pudo ejecutar el generador de fixtures.", e);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException ioException) {
                throw ioException;
            }
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IOException("Falló la generación de fixtures CSV.", cause);
        }
    }

    private static void parseMustFail(CsvConsumptionParser parser, Path file) throws IOException {
        try {
            parser.parse(file, AUGUST_2026);
        } catch (CsvValidationException expected) {
            return;
        }
        throw new AssertionError(file.getFileName() + " debería ser rechazado por el parser");
    }
}

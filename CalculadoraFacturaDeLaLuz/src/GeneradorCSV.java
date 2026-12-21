import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

public class GeneradorCSV {
    private static final ZoneId SPANISH_ZONE = ZoneId.of("Europe/Madrid");
    private static final YearMonth DEFAULT_MONTH = YearMonth.of(2026, 8);

    public static void main(String[] args) throws IOException {
        if (args.length > 1) {
            throw new IllegalArgumentException("Uso: java -cp out GeneradorCSV [directorio-salida]");
        }
        Path outputDirectory = args.length == 0 ? Path.of("ejemplos") : Path.of(args[0]);
        Files.createDirectories(outputDirectory);
        generate(outputDirectory);
    }

    private static void generate(Path outputDirectory) throws IOException {
        ZonedDateTime startOfMonth = DEFAULT_MONTH.atDay(1).atStartOfDay(SPANISH_ZONE);
        ZonedDateTime startOfNextMonth = DEFAULT_MONTH.plusMonths(1).atDay(1).atStartOfDay(SPANISH_ZONE);
        List<ZonedDateTime> fullMonth = hoursBetween(startOfMonth, startOfNextMonth);
        writeCsv(outputDirectory, "agosto_2026.csv", fullMonth, 42);
        writeCsv(outputDirectory, "caso_mes_completo.csv", fullMonth, 42);

        ZonedDateTime partialStart = DEFAULT_MONTH.atDay(5).atTime(7, 0).atZone(SPANISH_ZONE);
        ZonedDateTime partialEnd = DEFAULT_MONTH.atDay(26).atTime(23, 0).atZone(SPANISH_ZONE);
        writeCsv(outputDirectory, "caso_mes_incompleto.csv",
                hoursBetween(partialStart, partialEnd.plusHours(1)), 43);

        List<ZonedDateTime> hourGaps = new ArrayList<>();
        hourGaps.addAll(hoursBetween(DEFAULT_MONTH.atDay(10).atTime(7, 0).atZone(SPANISH_ZONE),
                DEFAULT_MONTH.atDay(10).atTime(10, 0).atZone(SPANISH_ZONE)));
        hourGaps.addAll(hoursBetween(DEFAULT_MONTH.atDay(10).atTime(13, 0).atZone(SPANISH_ZONE),
                DEFAULT_MONTH.atDay(10).atTime(16, 0).atZone(SPANISH_ZONE)));
        writeCsv(outputDirectory, "caso_huecos_entre_horas.csv", hourGaps, 44);

        List<ZonedDateTime> dayGaps = new ArrayList<>();
        dayGaps.addAll(hoursBetween(DEFAULT_MONTH.atDay(2).atTime(8, 0).atZone(SPANISH_ZONE),
                DEFAULT_MONTH.atDay(2).atTime(11, 0).atZone(SPANISH_ZONE)));
        dayGaps.addAll(hoursBetween(DEFAULT_MONTH.atDay(5).atTime(17, 0).atZone(SPANISH_ZONE),
                DEFAULT_MONTH.atDay(5).atTime(20, 0).atZone(SPANISH_ZONE)));
        writeCsv(outputDirectory, "caso_huecos_entre_dias.csv", dayGaps, 45);
        writeCsv(outputDirectory, "caso_un_registro.csv",
                List.of(DEFAULT_MONTH.atDay(15).atTime(14, 0).atZone(SPANISH_ZONE)), 46);

        writeFixture(outputDirectory, "caso_formatos_compatibles.csv", List.of(
                "\uFEFFfecha-hora;consumo_kWh",
                "",
                "# BOM, comentario, separadores mezclados y coma/punto decimal",
                "2026-08-10T10:00:00+02:00;0,555",
                "2026-08-10T12:00:00+02:00 0.755",
                "2026-08-10T14:00:00+02:00,0,875",
                "2026-08-10T16:00:00+02:00;0"));
        writeFixture(outputDirectory, "caso_columnas_invertidas.csv", List.of(
                "consumption_kWh,timestamp",
                "0,555,2026-08-10T10:00:00+02:00"));
        writeCsv(outputDirectory, "caso_dst_primavera_2026.csv",
                hoursBetween(YearMonth.of(2026, 3).atDay(29).atStartOfDay(SPANISH_ZONE),
                        YearMonth.of(2026, 3).atDay(30).atStartOfDay(SPANISH_ZONE)), 47);
        writeCsv(outputDirectory, "caso_dst_otono_2026.csv",
                hoursBetween(YearMonth.of(2026, 10).atDay(25).atStartOfDay(SPANISH_ZONE),
                        YearMonth.of(2026, 10).atDay(26).atStartOfDay(SPANISH_ZONE)), 48);

        writeEmptyFixture(outputDirectory, "caso_error_archivo_vacio.csv");
        writeFixture(outputDirectory, "caso_error_sin_registros.csv",
                List.of("fecha-hora;consumo_kWh"));
        writeFixture(outputDirectory, "caso_error_solo_comentarios.csv",
                List.of("# archivo sin registros", "", "# sigue vacío"));
        writeFixture(outputDirectory, "caso_error_cabecera.csv", List.of(
                "fecha-hora;consumo_kWh;observacion",
                "2026-08-10T10:00:00+02:00;0.500;dato"));
        writeFixture(outputDirectory, "caso_error_sin_delimitador.csv",
                List.of("fecha-hora;consumo_kWh", "2026-08-10T10:00:00+02:00"));
        writeFixture(outputDirectory, "caso_error_fecha_invalida.csv", List.of(
                "fecha-hora;consumo_kWh",
                "fecha-invalida;0.500"));
        writeFixture(outputDirectory, "caso_error_sin_zona.csv", List.of(
                "fecha-hora;consumo_kWh",
                "2026-08-10T10:00:00;0.500"));
        writeFixture(outputDirectory, "caso_error_cuarto_horario.csv", List.of(
                "fecha-hora;consumo_kWh",
                "2026-08-10T10:15:00+02:00;0.500"));
        writeFixture(outputDirectory, "caso_error_consumo_no_numerico.csv", List.of(
                "fecha-hora;consumo_kWh",
                "2026-08-10T10:00:00+02:00;no-es-numero"));
        writeFixture(outputDirectory, "caso_error_consumo_vacio.csv", List.of(
                "fecha-hora;consumo_kWh",
                "2026-08-10T10:00:00+02:00;"));
        writeFixture(outputDirectory, "caso_error_consumo_negativo.csv", List.of(
                "fecha-hora;consumo_kWh",
                "2026-08-10T10:00:00+02:00;-0.500"));
        writeFixture(outputDirectory, "caso_error_fuera_periodo.csv", List.of(
                "fecha-hora;consumo_kWh",
                "2026-01-01T00:00:00+01:00;0.500"));
        writeFixture(outputDirectory, "caso_error_fecha_duplicada.csv", List.of(
                "fecha-hora;consumo_kWh",
                "2026-08-10T10:00:00+02:00;0.500",
                "2026-08-10T10:00:00+02:00;0.700"));
        writeFixture(outputDirectory, "caso_error_instante_duplicado_offsets.csv", List.of(
                "fecha-hora;consumo_kWh",
                "2026-08-10T10:00:00+02:00;0.500",
                "2026-08-10T09:00:00+01:00;0.700"));
    }

    private static List<ZonedDateTime> hoursBetween(ZonedDateTime start, ZonedDateTime end) {
        List<ZonedDateTime> hours = new ArrayList<>();
        for (ZonedDateTime hour = start; hour.isBefore(end); hour = hour.plusHours(1)) {
            hours.add(hour);
        }
        return hours;
    }

    private static void writeCsv(Path outputDirectory, String filename,
                                 List<ZonedDateTime> hours, long seed) throws IOException {
        Random random = new Random(seed);
        List<String> lines = new ArrayList<>();
        lines.add("fecha-hora;consumo_kWh");
        for (ZonedDateTime hour : hours) {
            lines.add(String.format(Locale.ROOT, "%s;%.3f",
                    hour.toOffsetDateTime(), generateConsumption(hour.getHour(), random)));
        }
        writeFixture(outputDirectory, filename, lines);
    }

    private static void writeFixture(Path outputDirectory, String filename,
                                     List<String> lines) throws IOException {
        Path file = outputDirectory.resolve(filename);
        Files.write(file, lines, StandardCharsets.UTF_8);
        System.out.println("Generado " + file.toAbsolutePath() + " (" + lines.size() + " registros)");
    }

    private static void writeEmptyFixture(Path outputDirectory, String filename) throws IOException {
        Path file = outputDirectory.resolve(filename);
        Files.writeString(file, "", StandardCharsets.UTF_8);
        System.out.println("Generado " + file.toAbsolutePath() + " (archivo vacio)");
    }

    private static double generateConsumption(int hour, Random random) {
        if (hour <= 6) return 0.18 + random.nextDouble() * 0.17;
        if (hour <= 11) return 0.30 + random.nextDouble() * 0.35;
        if (hour <= 17) return 0.80 + random.nextDouble() * 0.65;
        if (hour <= 22) return 0.95 + random.nextDouble() * 0.80;
        return 0.35 + random.nextDouble() * 0.25;
    }
}

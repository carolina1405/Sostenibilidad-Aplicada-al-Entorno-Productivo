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
    public static void main(String[] args) throws IOException {
        ZoneId zona = ZoneId.of("Europe/Madrid");
        YearMonth mes = YearMonth.of(2026, 8);
        ZonedDateTime inicioMes = mes.atDay(1).atStartOfDay(zona);
        ZonedDateTime finMes = mes.plusMonths(1).atDay(1).atStartOfDay(zona);

        List<ZonedDateTime> mesCompleto = hoursBetween(inicioMes, finMes);
        writeCsv(Path.of("agosto_2026.csv"), mesCompleto, 42);
        writeCsv(Path.of("caso_mes_completo.csv"), mesCompleto, 42);

        ZonedDateTime inicioParcial = mes.atDay(5).atTime(7, 0).atZone(zona);
        ZonedDateTime finParcial = mes.atDay(26).atTime(23, 0).atZone(zona);
        writeCsv(Path.of("caso_mes_incompleto.csv"),
                hoursBetween(inicioParcial, finParcial.plusHours(1)), 43);

        List<ZonedDateTime> huecosHoras = new ArrayList<>();
        huecosHoras.addAll(hoursBetween(mes.atDay(10).atTime(7, 0).atZone(zona),
                mes.atDay(10).atTime(10, 0).atZone(zona)));
        huecosHoras.addAll(hoursBetween(mes.atDay(10).atTime(13, 0).atZone(zona),
                mes.atDay(10).atTime(16, 0).atZone(zona)));
        writeCsv(Path.of("caso_huecos_entre_horas.csv"), huecosHoras, 44);

        List<ZonedDateTime> huecosDias = new ArrayList<>();
        huecosDias.addAll(hoursBetween(mes.atDay(2).atTime(8, 0).atZone(zona),
                mes.atDay(2).atTime(11, 0).atZone(zona)));
        huecosDias.addAll(hoursBetween(mes.atDay(5).atTime(17, 0).atZone(zona),
                mes.atDay(5).atTime(20, 0).atZone(zona)));
        writeCsv(Path.of("caso_huecos_entre_dias.csv"), huecosDias, 45);

        writeCsv(Path.of("caso_un_registro.csv"),
                List.of(mes.atDay(15).atTime(14, 0).atZone(zona)), 46);
    }

    private static List<ZonedDateTime> hoursBetween(ZonedDateTime start, ZonedDateTime end) {
        List<ZonedDateTime> hours = new ArrayList<>();
        for (ZonedDateTime hour = start; hour.isBefore(end); hour = hour.plusHours(1)) {
            hours.add(hour);
        }
        return hours;
    }

    private static void writeCsv(Path file, List<ZonedDateTime> hours, long seed) throws IOException {
        Random random = new Random(seed);
        List<String> lines = new ArrayList<>();
        lines.add("fecha-hora;consumo_kWh");
        for (ZonedDateTime hour : hours) {
            lines.add(String.format(Locale.forLanguageTag("es-ES"), "%s;%.3f",
                    hour.toOffsetDateTime(), generateConsumption(hour.getHour(), random)));
        }
        Files.write(file, lines, StandardCharsets.UTF_8);
        System.out.println("Generado " + file.toAbsolutePath() + " (" + hours.size() + " horas)");
    }

    private static double generateConsumption(int hour, Random random) {
        if (hour <= 6) return 0.18 + random.nextDouble() * 0.17;
        if (hour <= 11) return 0.30 + random.nextDouble() * 0.35;
        if (hour <= 17) return 0.80 + random.nextDouble() * 0.65;
        if (hour <= 22) return 0.95 + random.nextDouble() * 0.80;
        return 0.35 + random.nextDouble() * 0.25;
    }
}

package parser;

import model.ConsumptionRecord;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.AccessDeniedException;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class CsvConsumptionParser {
    private static final ZoneId SPANISH_ZONE = ZoneId.of("Europe/Madrid");

    public static Path resolveCsvPath(String input) {
        String trimmed = input.trim();
        if (trimmed.length() >= 2
                && ((trimmed.startsWith("\"") && trimmed.endsWith("\""))
                || (trimmed.startsWith("'") && trimmed.endsWith("'")))) {
            trimmed = trimmed.substring(1, trimmed.length() - 1).trim();
        }
        if (trimmed.isEmpty()) {
            throw new CsvValidationException("debes indicar la ruta del CSV de consumos.");
        }

        Path file;
        try {
            file = Path.of(trimmed);
        } catch (InvalidPathException e) {
            throw new CsvValidationException("la ruta del CSV contiene caracteres no válidos: "
                    + trimmed, e);
        }
        if (trimmed.toLowerCase(Locale.ROOT).endsWith(".csv")) {
            return file;
        }

        Path withCsvExtension;
        try {
            withCsvExtension = Path.of(trimmed + ".csv");
        } catch (InvalidPathException e) {
            throw new CsvValidationException("la ruta del CSV contiene caracteres no válidos: "
                    + trimmed + ".csv", e);
        }
        if (Files.isRegularFile(withCsvExtension)) {
            return withCsvExtension;
        }
        if (Files.isRegularFile(file)) {
            return file;
        }
        return withCsvExtension;
    }

    public List<ConsumptionRecord> parse(Path file, YearMonth month) throws IOException {
        Map<Instant, ConsumptionRecord> recordsByHour = new HashMap<>();
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (NoSuchFileException e) {
            throw new CsvFileException("no se encontró el archivo CSV: " + file, e);
        } catch (AccessDeniedException e) {
            throw new CsvFileException("no hay permiso para leer el archivo CSV: " + file, e);
        } catch (IOException e) {
            throw new CsvFileException("no se pudo leer el archivo CSV: " + file, e);
        }

        for (int lineNumber = 0; lineNumber < lines.size(); lineNumber++) {
            String line = lines.get(lineNumber).trim();
            if (lineNumber == 0) {
                line = line.replace("\uFEFF", "");
                line = line.trim();
            }
            if (line.isEmpty() || line.startsWith("#")
                    || lineNumber == 0 && line.toLowerCase(Locale.ROOT).contains("fecha")) {
                continue;
            }

            String[] columns = parseColumns(line);
            if (columns.length != 2) {
                throw new CsvValidationException("línea " + (lineNumber + 1)
                        + " del CSV: se esperan fecha-hora y consumo separados por punto y coma, "
                        + "coma o espacios.");
            }

            Instant timestamp = parseInstant(columns[0].trim());
            ZonedDateTime localTimestamp = timestamp.atZone(SPANISH_ZONE);
            if (localTimestamp.getMinute() != 0 || localTimestamp.getSecond() != 0
                    || localTimestamp.getNano() != 0) {
                throw new CsvValidationException("la fecha-hora debe coincidir con el inicio de una hora "
                        + "(línea " + (lineNumber + 1) + ").");
            }

            BigDecimal consumption = parseDecimal(columns[1].trim(), "consumo en línea " + (lineNumber + 1));
            if (consumption.signum() < 0) {
                throw new CsvValidationException("el consumo no puede ser negativo (línea "
                        + (lineNumber + 1) + ").");
            }
            if (!isInMonth(timestamp, month)) {
                throw new CsvValidationException("la fecha " + columns[0]
                        + " no pertenece al mes seleccionado.");
            }
            if (recordsByHour.putIfAbsent(timestamp,
                    new ConsumptionRecord(timestamp, consumption)) != null) {
                throw new CsvValidationException("fecha-hora duplicada en el CSV: " + columns[0]);
            }
        }

        List<ConsumptionRecord> records = new ArrayList<>(recordsByHour.values());
        records.sort(Comparator.comparing(ConsumptionRecord::timestamp));
        if (records.isEmpty()) {
            throw new CsvValidationException("el CSV no contiene registros de consumo.");
        }
        return records;
    }

    public static String[] parseColumns(String line) {
        int semicolon = line.indexOf(';');
        if (semicolon >= 0) {
            String[] columns = line.split(";", -1);
            for (int i = 0; i < columns.length; i++) {
                columns[i] = columns[i].trim();
            }
            return columns;
        }

        int comma = line.indexOf(',');
        if (comma >= 0) {
            return new String[] {
                    line.substring(0, comma).trim(),
                    line.substring(comma + 1).trim()
            };
        }
        return line.trim().split("\\s+", 2);
    }

    public static BigDecimal parseDecimal(String text, String description) {
        try {
            return new BigDecimal(text.replace(',', '.'));
        } catch (NumberFormatException e) {
            throw new CsvValidationException("valor no válido para " + description + ": " + text, e);
        }
    }

    public static Instant parseInstant(String text) {
        try {
            return Instant.parse(text);
        } catch (DateTimeParseException ignored) {
            try {
                return ZonedDateTime.parse(text).toInstant();
            } catch (DateTimeParseException e) {
                throw new CsvValidationException("fecha-hora ISO-8601 no válida: " + text, e);
            }
        }
    }

    private static boolean isInMonth(Instant timestamp, YearMonth month) {
        Instant start = month.atDay(1).atStartOfDay(SPANISH_ZONE).toInstant();
        Instant end = month.plusMonths(1).atDay(1).atStartOfDay(SPANISH_ZONE).toInstant();
        return !timestamp.isBefore(start) && timestamp.isBefore(end);
    }
}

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
import java.time.LocalDate;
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
        return parse(file,
                month.atDay(1).atStartOfDay(SPANISH_ZONE).toInstant(),
                month.plusMonths(1).atDay(1).atStartOfDay(SPANISH_ZONE).toInstant());
    }

    public List<ConsumptionRecord> parse(Path file, Instant periodStart, Instant periodEnd)
            throws IOException {
        if (periodStart == null || periodEnd == null || !periodEnd.isAfter(periodStart)) {
            throw new CsvValidationException("el intervalo de fechas del CSV no es válido.");
        }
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

        int timestampColumn = 0;
        int consumptionColumn = 1;
        for (int lineNumber = 0; lineNumber < lines.size(); lineNumber++) {
            String line = lines.get(lineNumber).trim();
            if (lineNumber == 0) {
                line = line.replace("\uFEFF", "");
                line = line.trim();
            }
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }

            if (lineNumber == 0 && isHeader(line)) {
                int[] indexes = headerColumnIndexes(line);
                timestampColumn = indexes[0];
                consumptionColumn = indexes[1];
                continue;
            }

            String[] columns = parseDataColumns(line);
            if (columns.length != 2) {
                throw new CsvValidationException("línea " + (lineNumber + 1)
                        + " del CSV: se esperan fecha-hora y consumo separados por punto y coma, "
                        + "coma o espacios.");
            }

            if (timestampColumn >= columns.length || consumptionColumn >= columns.length) {
                throw new CsvValidationException("la cabecera del CSV debe incluir una columna de "
                        + "fecha-hora y otra de consumo.");
            }
            Instant timestamp = parseInstant(columns[timestampColumn].trim());
            ZonedDateTime localTimestamp = timestamp.atZone(SPANISH_ZONE);
            if (localTimestamp.getMinute() != 0 || localTimestamp.getSecond() != 0
                    || localTimestamp.getNano() != 0) {
                throw new CsvValidationException("formato no soportado: el consumo debe ser horario "
                        + "y coincidir con el inicio de una hora; no se convierten datos cuarto-horarios "
                        + "(línea " + (lineNumber + 1) + ").");
            }

            BigDecimal consumption = parseDecimal(columns[consumptionColumn].trim(),
                    "consumo en línea " + (lineNumber + 1));
            if (consumption.signum() < 0) {
                throw new CsvValidationException("el consumo no puede ser negativo (línea "
                        + (lineNumber + 1) + ").");
            }
            if (timestamp.isBefore(periodStart) || !timestamp.isBefore(periodEnd)) {
                LocalDate selectedFrom = periodStart.atZone(SPANISH_ZONE).toLocalDate();
                LocalDate selectedUntil = periodEnd.minusNanos(1)
                        .atZone(SPANISH_ZONE).toLocalDate();
                throw new CsvValidationException("la fecha "
                        + columns[timestampColumn] + " está fuera del periodo seleccionado ("
                        + selectedFrom + " a " + selectedUntil + ", Europe/Madrid). "
                        + "Comprueba el año y mes indicados o el periodo elegido.");
            }
            if (recordsByHour.putIfAbsent(timestamp,
                    new ConsumptionRecord(timestamp, consumption)) != null) {
                throw new CsvValidationException("fecha-hora duplicada en el CSV: "
                        + columns[timestampColumn]);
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

    private static String[] parseDataColumns(String line) {
        int semicolon = line.indexOf(';');
        if (semicolon >= 0) {
            return new String[] {
                    unquote(line.substring(0, semicolon).trim()),
                    unquote(line.substring(semicolon + 1).trim())
            };
        }

        for (int index = 0; index < line.length(); index++) {
            char character = line.charAt(index);
            if (character != ',' && !Character.isWhitespace(character)) {
                continue;
            }
            String timestamp = unquote(line.substring(0, index).trim());
            String consumption = unquote(line.substring(index + 1).trim());
            if (timestamp.isEmpty() || consumption.isEmpty()) {
                continue;
            }
            if (canParseInstant(timestamp) && canParseDecimal(consumption)) {
                return new String[] { timestamp, consumption };
            }
            if (canParseDecimal(timestamp) && canParseInstant(consumption)) {
                return new String[] { timestamp, consumption };
            }
        }
        return parseColumns(line);
    }

    private static boolean isHeader(String line) {
        String normalized = line.toLowerCase(Locale.ROOT);
        boolean hasDate = normalized.contains("fecha") || normalized.contains("timestamp")
                || normalized.contains("datetime") || normalized.contains("date");
        boolean hasConsumption = normalized.contains("consumo") || normalized.contains("consumption")
                || normalized.contains("kwh") || normalized.contains("energy");
        return hasDate && hasConsumption;
    }

    private static int[] headerColumnIndexes(String line) {
        String[] columns = line.contains(";") ? line.split(";", -1)
                : line.contains(",") ? line.split(",", -1) : line.trim().split("\\s+");
        int timestampIndex = -1;
        int consumptionIndex = -1;
        for (int i = 0; i < columns.length; i++) {
            String name = columns[i].replace("\uFEFF", "").trim()
                    .replace("\"", "").toLowerCase(Locale.ROOT);
            if (name.contains("fecha") || name.contains("timestamp")
                    || name.contains("datetime") || name.equals("date")) {
                timestampIndex = i;
            } else if (name.contains("consumo") || name.contains("consumption")
                    || name.contains("kwh") || name.contains("energy")) {
                consumptionIndex = i;
            }
        }
        if (timestampIndex < 0 || consumptionIndex < 0 || columns.length != 2) {
            throw new CsvValidationException("cabecera no soportada: se esperan dos columnas "
                    + "de fecha-hora y consumo.");
        }
        return new int[] { timestampIndex, consumptionIndex };
    }

    private static String unquote(String value) {
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            return value.substring(1, value.length() - 1).trim();
        }
        return value;
    }

    private static boolean canParseInstant(String value) {
        try {
            parseInstant(value);
            return true;
        } catch (CsvValidationException e) {
            return false;
        }
    }

    private static boolean canParseDecimal(String value) {
        try {
            new BigDecimal(value.replace(',', '.'));
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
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

}

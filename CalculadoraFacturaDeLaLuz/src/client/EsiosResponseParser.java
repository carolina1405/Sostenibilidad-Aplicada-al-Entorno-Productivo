package client;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class EsiosResponseParser {
    private EsiosResponseParser() {
    }

    public static Map<Instant, BigDecimal> parsePrices(String json) throws EsiosApiException {
        Object parsed = new JsonReader(json).readDocument();
        if (!(parsed instanceof Map<?, ?> response)) {
            throw new EsiosApiException("la respuesta de ESIOS no es un objeto JSON.");
        }

        Object values = response.get("values");
        if (values == null && response.get("indicator") instanceof Map<?, ?> indicator) {
            values = indicator.get("values");
        }
        if (!(values instanceof List<?> valueList)) {
            throw new EsiosApiException("la respuesta de ESIOS no contiene una lista de valores.");
        }

        Map<Instant, BigDecimal> prices = new HashMap<>();
        for (int index = 0; index < valueList.size(); index++) {
            Object value = valueList.get(index);
            if (!(value instanceof Map<?, ?> valueObject)) {
                throw new EsiosApiException("el valor " + (index + 1) + " de ESIOS no es un objeto.");
            }

            String timestampText = stringValue(valueObject.get("datetime_utc"));
            if (timestampText == null) {
                timestampText = stringValue(valueObject.get("datetime"));
            }
            if (timestampText == null) {
                throw new EsiosApiException("ESIOS devolvió un valor sin fecha-hora (elemento "
                        + (index + 1) + ").");
            }

            BigDecimal price = decimalValue(valueObject.get("value"), index);
            Instant timestamp = parseTimestamp(timestampText);
            BigDecimal pricePerKwh = price.movePointLeft(3);
            if (prices.putIfAbsent(timestamp, pricePerKwh) != null) {
                throw new EsiosApiException("ESIOS devolvió más de un precio para " + timestamp + ".");
            }
        }
        if (prices.isEmpty()) {
            throw new EsiosApiException("ESIOS no devolvió precios PVPC para el periodo seleccionado.");
        }
        return Map.copyOf(prices);
    }

    private static String stringValue(Object value) {
        return value instanceof String text && !text.isBlank() ? text : null;
    }

    private static BigDecimal decimalValue(Object value, int index) throws EsiosApiException {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof String text) {
            try {
                return new BigDecimal(text);
            } catch (NumberFormatException e) {
                throw new EsiosApiException("ESIOS devolvió un precio no numérico en el elemento "
                        + (index + 1) + ".", e);
            }
        }
        throw new EsiosApiException("ESIOS devolvió un valor sin precio numérico (elemento "
                + (index + 1) + ").");
    }

    private static Instant parseTimestamp(String timestamp) throws EsiosApiException {
        try {
            return Instant.parse(timestamp);
        } catch (DateTimeParseException ignored) {
            try {
                return ZonedDateTime.parse(timestamp).toInstant();
            } catch (DateTimeParseException e) {
                throw new EsiosApiException("ESIOS devolvió una fecha-hora no válida: " + timestamp, e);
            }
        }
    }

    private static final class JsonReader {
        private final String json;
        private int position;

        private JsonReader(String json) throws EsiosApiException {
            if (json == null) {
                throw new EsiosApiException("ESIOS devolvió una respuesta JSON vacía.");
            }
            this.json = json;
        }

        private Object readDocument() throws EsiosApiException {
            skipWhitespace();
            Object value = readValue();
            skipWhitespace();
            if (position != json.length()) {
                throw error("hay contenido inesperado después del valor JSON");
            }
            return value;
        }

        private Object readValue() throws EsiosApiException {
            skipWhitespace();
            if (position >= json.length()) {
                throw error("la respuesta terminó antes de completar el valor JSON");
            }
            return switch (json.charAt(position)) {
                case '{' -> readObject();
                case '[' -> readArray();
                case '"' -> readString();
                case 't' -> readLiteral("true", Boolean.TRUE);
                case 'f' -> readLiteral("false", Boolean.FALSE);
                case 'n' -> readLiteral("null", null);
                default -> readNumber();
            };
        }

        private Map<String, Object> readObject() throws EsiosApiException {
            position++;
            skipWhitespace();
            Map<String, Object> object = new HashMap<>();
            if (consume('}')) {
                return object;
            }
            while (true) {
                skipWhitespace();
                if (position >= json.length() || json.charAt(position) != '"') {
                    throw error("se esperaba una clave de objeto");
                }
                String key = readString();
                skipWhitespace();
                require(':');
                Object value = readValue();
                if (object.containsKey(key)) {
                    throw error("clave JSON duplicada: " + key);
                }
                object.put(key, value);
                skipWhitespace();
                if (consume('}')) {
                    return object;
                }
                require(',');
            }
        }

        private List<Object> readArray() throws EsiosApiException {
            position++;
            skipWhitespace();
            List<Object> array = new ArrayList<>();
            if (consume(']')) {
                return array;
            }
            while (true) {
                array.add(readValue());
                skipWhitespace();
                if (consume(']')) {
                    return array;
                }
                require(',');
            }
        }

        private String readString() throws EsiosApiException {
            require('"');
            StringBuilder value = new StringBuilder();
            while (position < json.length()) {
                char character = json.charAt(position++);
                if (character == '"') {
                    return value.toString();
                }
                if (character < 0x20) {
                    throw error("carácter de control no escapado dentro de una cadena");
                }
                if (character != '\\') {
                    value.append(character);
                    continue;
                }
                if (position >= json.length()) {
                    throw error("secuencia de escape incompleta");
                }
                char escaped = json.charAt(position++);
                switch (escaped) {
                    case '"', '\\', '/' -> value.append(escaped);
                    case 'b' -> value.append('\b');
                    case 'f' -> value.append('\f');
                    case 'n' -> value.append('\n');
                    case 'r' -> value.append('\r');
                    case 't' -> value.append('\t');
                    case 'u' -> value.append(readUnicodeEscape());
                    default -> throw error("secuencia de escape no válida");
                }
            }
            throw error("cadena JSON sin cerrar");
        }

        private char readUnicodeEscape() throws EsiosApiException {
            if (position + 4 > json.length()) {
                throw error("escape Unicode incompleto");
            }
            int codeUnit = 0;
            for (int i = 0; i < 4; i++) {
                int digit = Character.digit(json.charAt(position++), 16);
                if (digit < 0) {
                    throw error("escape Unicode no válido");
                }
                codeUnit = codeUnit * 16 + digit;
            }
            return (char) codeUnit;
        }

        private Object readNumber() throws EsiosApiException {
            int start = position;
            consume('-');
            if (consume('0')) {
                if (hasDigit()) {
                    throw error("número JSON con cero inicial no válido");
                }
            } else {
                requireDigits();
            }
            if (consume('.')) {
                requireDigits();
            }
            if (consume('e') || consume('E')) {
                if (!consume('+')) {
                    consume('-');
                }
                requireDigits();
            }
            try {
                return new BigDecimal(json.substring(start, position));
            } catch (NumberFormatException e) {
                throw new EsiosApiException("ESIOS devolvió un número JSON no válido.", e);
            }
        }

        private Object readLiteral(String literal, Object value) throws EsiosApiException {
            if (!json.startsWith(literal, position)) {
                throw error("valor JSON no válido");
            }
            position += literal.length();
            return value;
        }

        private void requireDigits() throws EsiosApiException {
            int start = position;
            while (hasDigit()) {
                position++;
            }
            if (start == position) {
                throw error("se esperaba un dígito");
            }
        }

        private boolean hasDigit() {
            return position < json.length() && json.charAt(position) >= '0'
                    && json.charAt(position) <= '9';
        }

        private void skipWhitespace() {
            while (position < json.length()) {
                char character = json.charAt(position);
                if (character != ' ' && character != '\n' && character != '\r' && character != '\t') {
                    return;
                }
                position++;
            }
        }

        private boolean consume(char expected) {
            if (position < json.length() && json.charAt(position) == expected) {
                position++;
                return true;
            }
            return false;
        }

        private void require(char expected) throws EsiosApiException {
            if (!consume(expected)) {
                throw error("se esperaba '" + expected + "'");
            }
        }

        private EsiosApiException error(String message) {
            return new EsiosApiException("respuesta JSON de ESIOS no válida en posición "
                    + position + ": " + message + ".");
        }
    }
}

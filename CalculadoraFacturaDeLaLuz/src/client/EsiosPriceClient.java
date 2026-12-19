package client;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.ConcurrentHashMap;

public final class EsiosPriceClient implements EsiosPriceService {
    private static final ZoneId SPANISH_ZONE = ZoneId.of("Europe/Madrid");
    private static final String API_URL = "https://api.esios.ree.es/indicators/1001";
    private static final Pattern VALUES_ARRAY = Pattern.compile("\"values\"\\s*:\\s*\\[(.*?)]", Pattern.DOTALL);
    private static final Pattern VALUE_OBJECT = Pattern.compile("\\{([^{}]*)}");
    private static final Pattern UTC_TIMESTAMP = Pattern.compile("\"datetime_utc\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern LOCAL_TIMESTAMP = Pattern.compile("\"datetime\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern PRICE = Pattern.compile(
            "\"value\"\\s*:\\s*(-?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][+-]?\\d+)?)");
    private final Map<String, Map<Instant, BigDecimal>> cache = new ConcurrentHashMap<>();

    public EsiosPriceClient() {
    }

    @Override
    public Map<Instant, BigDecimal> fetchHourlyPrices(Instant start, Instant end) throws IOException {
        String cacheKey = start + "/" + end;
        Map<Instant, BigDecimal> cached = cache.get(cacheKey);
        if (cached != null) {
            return Map.copyOf(cached);
        }
        String apiKey = System.getenv("ESIOS_API_TOKEN");
        if (apiKey == null || apiKey.isBlank()) {
            throw new EsiosConfigurationException("falta ESIOS_API_TOKEN. Solicita un token personal en "
                    + "https://www.esios.ree.es/es/token y configúralo como variable de entorno.");
        }

        String query = "?start_date=" + encode(DateTimeFormatter.ISO_INSTANT.format(start))
                + "&end_date=" + encode(DateTimeFormatter.ISO_INSTANT.format(end))
                + "&geo_ids%5B%5D=8741";
        HttpRequest request = HttpRequest.newBuilder(URI.create(API_URL + query))
                .timeout(java.time.Duration.ofSeconds(30))
                .header("Accept", "application/json")
                .header("x-api-key", apiKey)
                .GET()
                .build();

        HttpResponse<String> response;
        try {
            response = HttpClient.newBuilder()
                    .connectTimeout(java.time.Duration.ofSeconds(15))
                    .build()
                    .send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException e) {
            throw new EsiosApiException("la consulta de precios a ESIOS excedió el tiempo de espera.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new EsiosApiException("la consulta de precios a ESIOS fue interrumpida.", e);
        } catch (IOException e) {
            throw new EsiosApiException("no se pudo conectar con ESIOS.", e);
        }
        if (response.statusCode() != 200) {
            String detail = response.statusCode() == 401 || response.statusCode() == 403
                    ? "comprueba que ESIOS_API_TOKEN sea válido."
                    : "respuesta HTTP " + response.statusCode() + ".";
            throw new EsiosApiException("no se pudieron obtener los precios de ESIOS: " + detail);
        }
        Map<Instant, BigDecimal> prices = parsePrices(response.body());
        cache.put(cacheKey, Map.copyOf(prices));
        return Map.copyOf(prices);
    }

    private static Map<Instant, BigDecimal> parsePrices(String json) throws IOException {
        Matcher valuesMatcher = VALUES_ARRAY.matcher(json);
        if (!valuesMatcher.find()) {
            throw new EsiosApiException("la respuesta de ESIOS no contiene una lista de valores.");
        }

        Map<Instant, BigDecimal> prices = new HashMap<>();
        Matcher objectMatcher = VALUE_OBJECT.matcher(valuesMatcher.group(1));
        while (objectMatcher.find()) {
            String valueObject = objectMatcher.group(1);
            Matcher timestampMatcher = UTC_TIMESTAMP.matcher(valueObject);
            if (!timestampMatcher.find()) {
                timestampMatcher = LOCAL_TIMESTAMP.matcher(valueObject);
                if (!timestampMatcher.find()) {
                    throw new EsiosApiException("ESIOS devolvió un valor sin fecha-hora.");
                }
            }
            Matcher priceMatcher = PRICE.matcher(valueObject);
            if (!priceMatcher.find()) {
                throw new EsiosApiException("ESIOS devolvió un valor sin precio numérico.");
            }

            Instant timestamp = parseTimestamp(timestampMatcher.group(1));
            BigDecimal pricePerKwh = new BigDecimal(priceMatcher.group(1)).movePointLeft(3);
            if (prices.putIfAbsent(timestamp, pricePerKwh) != null) {
                throw new EsiosApiException("ESIOS devolvió más de un precio para " + timestamp + ".");
            }
        }
        if (prices.isEmpty()) {
            throw new EsiosApiException("ESIOS no devolvió precios PVPC para el periodo seleccionado.");
        }
        return prices;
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

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}

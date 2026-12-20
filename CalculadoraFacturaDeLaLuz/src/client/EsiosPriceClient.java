package client;

import config.RuleCatalog;
import model.RegulatoryRule;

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
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class EsiosPriceClient implements EsiosPriceService {
    private static final String API_URL = "https://api.esios.ree.es/indicators/";
    private static final java.time.Duration RANGE_SIZE = java.time.Duration.ofDays(7);
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(15))
            .build();
    private final Map<String, Map<Instant, BigDecimal>> cache = new ConcurrentHashMap<>();

    public EsiosPriceClient() {
    }

    @Override
    public Map<Instant, BigDecimal> fetchHourlyPrices(Instant start, Instant end) throws IOException {
        RegulatoryRule rule = RuleCatalog.loadDefault().select(
                LocalDate.now(ZoneId.of("Europe/Madrid")), "PENINSULA", "2.0TD");
        return fetchHourlyPrices(start, end, rule.esiosIndicatorId(), rule.esiosGeoId());
    }

    @Override
    public Map<Instant, BigDecimal> fetchHourlyPrices(Instant start, Instant end,
                                                      int indicatorId, int geoId) throws IOException {
        if (start == null || end == null || !end.isAfter(start)) {
            throw new EsiosApiException("el rango horario solicitado a ESIOS no es válido.");
        }
        if (indicatorId <= 0 || geoId <= 0) {
            throw new EsiosApiException("el indicador y la zona ESIOS deben ser positivos.");
        }
        String cacheKey = indicatorId + "/" + geoId + "/" + start + "/" + end;
        Map<Instant, BigDecimal> cached = cache.get(cacheKey);
        if (cached != null) {
            return Map.copyOf(cached);
        }
        String apiKey = System.getenv("ESIOS_API_TOKEN");
        if (apiKey == null || apiKey.isBlank()) {
            throw new EsiosConfigurationException("falta ESIOS_API_TOKEN. Solicita un token personal en "
                    + "https://www.esios.ree.es/es/token y configúralo como variable de entorno.");
        }

        Map<Instant, BigDecimal> allPrices = new HashMap<>();
        Instant rangeStart = start;
        while (rangeStart.isBefore(end)) {
            Instant rangeEnd = rangeStart.plus(RANGE_SIZE);
            if (rangeEnd.isAfter(end)) {
                rangeEnd = end;
            }
            Map<Instant, BigDecimal> rangePrices =
                    fetchRange(rangeStart, rangeEnd, apiKey, indicatorId, geoId);
            if (rangePrices.isEmpty()) {
                throw new EsiosApiException("ESIOS no devolvió valores para el tramo "
                        + rangeStart + " - " + rangeEnd + ".");
            }
            allPrices.putAll(rangePrices);
            rangeStart = rangeEnd;
        }
        if (allPrices.isEmpty()) {
            throw new EsiosApiException("ESIOS no devolvió precios PVPC para el periodo seleccionado.");
        }
        Map<Instant, BigDecimal> immutablePrices = Map.copyOf(allPrices);
        cache.put(cacheKey, immutablePrices);
        return immutablePrices;
    }

    private Map<Instant, BigDecimal> fetchRange(Instant start, Instant end, String apiKey,
                                                int indicatorId, int geoId)
            throws IOException {
        String query = "?start_date=" + encode(DateTimeFormatter.ISO_INSTANT.format(start))
                + "&end_date=" + encode(DateTimeFormatter.ISO_INSTANT.format(end))
                + "&geo_ids%5B%5D=" + geoId;
        HttpRequest request = HttpRequest.newBuilder(URI.create(API_URL + indicatorId + query))
                .timeout(java.time.Duration.ofSeconds(30))
                .header("Accept", "application/json")
                .header("x-api-key", apiKey)
                .GET()
                .build();

        HttpResponse<String> response;
        try {
            response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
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
        Map<Instant, BigDecimal> prices = EsiosResponseParser.parsePrices(response.body());
        return Map.copyOf(prices);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}

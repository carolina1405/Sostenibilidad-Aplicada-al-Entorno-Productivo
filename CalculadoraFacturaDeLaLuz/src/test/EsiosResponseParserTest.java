package test;

import client.EsiosApiException;
import client.EsiosResponseParser;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

public class EsiosResponseParserTest {
    public static void main(String[] args) throws EsiosApiException {
        String response = """
                {
                  "meta": {"pagination": {"page": 1}, "note": "escaped \\"value\\""},
                  "values": [
                    {"value": 20.5, "datetime_utc": "2026-08-10T08:00:00Z",
                     "extra": {"nested": [true, null, {"n": 1e2}]}},
                    {"value": "30", "datetime": "2026-08-10T11:00:00+02:00"}
                  ]
                }
                """;

        Map<Instant, BigDecimal> prices = EsiosResponseParser.parsePrices(response);
        assertDecimal("0.0205", prices.get(Instant.parse("2026-08-10T08:00:00Z")), "precio 1");
        assertDecimal("0.030", prices.get(Instant.parse("2026-08-10T09:00:00Z")), "precio 2");

        String wrappedResponse = """
                {
                  "indicator": {
                    "name": "PVPC",
                    "values": [
                      {"value": 45.25, "datetime_utc": "2026-08-10T08:00:00Z"}
                    ]
                  }
                }
                """;
        Map<Instant, BigDecimal> wrappedPrices =
                EsiosResponseParser.parsePrices(wrappedResponse);
        assertDecimal("0.04525", wrappedPrices.get(Instant.parse("2026-08-10T08:00:00Z")),
                "precio dentro de indicator.values");

        try {
            EsiosResponseParser.parsePrices("{\"values\":[{\"value\":1}]}");
            throw new AssertionError("se esperaba rechazar un valor sin fecha");
        } catch (EsiosApiException expected) {
            if (!expected.getMessage().contains("fecha-hora")) {
                throw expected;
            }
        }
        assertRejected("{\"values\":[]}", "sin precios");
        assertRejected("{\"values\":[}", "JSON no válido");
        System.out.println("EsiosResponseParserTest: OK");
    }

    private static void assertRejected(String json, String label) throws EsiosApiException {
        try {
            EsiosResponseParser.parsePrices(json);
            throw new AssertionError("se esperaba rechazar respuesta " + label);
        } catch (EsiosApiException expected) {
            if (expected.getMessage().isBlank()) {
                throw new AssertionError("el error debe explicar el rechazo");
            }
        }
    }

    private static void assertDecimal(String expected, BigDecimal actual, String label) {
        if (actual == null || new BigDecimal(expected).compareTo(actual) != 0) {
            throw new AssertionError(label + ": esperado " + expected + ", obtenido " + actual);
        }
    }
}

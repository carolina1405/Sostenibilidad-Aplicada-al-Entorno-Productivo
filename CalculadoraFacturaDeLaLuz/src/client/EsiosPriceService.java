package client;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

public interface EsiosPriceService {
    Map<Instant, BigDecimal> fetchHourlyPrices(Instant start, Instant end) throws IOException;

    default Map<Instant, BigDecimal> fetchHourlyPrices(Instant start, Instant end,
                                                       int indicatorId, int geoId) throws IOException {
        return fetchHourlyPrices(start, end);
    }
}

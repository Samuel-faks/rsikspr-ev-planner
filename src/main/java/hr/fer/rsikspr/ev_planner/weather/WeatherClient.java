package hr.fer.rsikspr.ev_planner.weather;

import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class WeatherClient {

    private static final Logger log = LoggerFactory.getLogger(WeatherClient.class);

    private final RestClient restClient;
    private final double fallbackTemperatureC;

    public WeatherClient(RestClient weatherRestClient,
                         @Value("${weather.fallback-temperature-c:5}") double fallbackTemperatureC) {
        this.restClient = weatherRestClient;
        this.fallbackTemperatureC = fallbackTemperatureC;
    }

    /**
     * Temperature at the given location and time. If the weather service fails
     * (5xx, timeout, connection refused, bad body), returns the fallback temperature.
     */
    public double temperatureC(double lat, double lon, Instant time) {
        try {
            WeatherResponse response = restClient.get()
                    .uri("/v1/temperature?lat={lat}&lon={lon}&time={time}", lat, lon, time)
                    .retrieve()
                    .body(WeatherResponse.class);

            if (response == null || response.temperatureC() == null) {
                log.warn("Weather service returned no temperature for lat={}, lon={}, time={}; using fallback {} °C",
                        lat, lon, time, fallbackTemperatureC);
                return fallbackTemperatureC;
            }
            return response.temperatureC();
        } catch (RestClientException e) {
            log.warn("Weather service unavailable for lat={}, lon={}, time={} ({}); using fallback {} °C",
                    lat, lon, time, e.getMessage(), fallbackTemperatureC);
            return fallbackTemperatureC;
        }
    }

    public double fallbackTemperatureC() {
        return fallbackTemperatureC;
    }
}

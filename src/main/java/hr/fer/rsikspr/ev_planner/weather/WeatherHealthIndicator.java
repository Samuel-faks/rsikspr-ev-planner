package hr.fer.rsikspr.ev_planner.weather;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Shows up as "weather" in /actuator/health. Deliberately NOT part of the readiness group:
 * the app keeps working without the weather service (fallback temperature).
 */
@Component
public class WeatherHealthIndicator implements HealthIndicator {

    private final RestClient restClient;
    private final String baseUrl;

    public WeatherHealthIndicator(RestClient weatherRestClient,
                                  @Value("${weather.base-url}") String baseUrl) {
        this.restClient = weatherRestClient;
        this.baseUrl = baseUrl;
    }

    @Override
    public Health health() {
        try {
            restClient.get()
                    .uri("/health")
                    .retrieve()
                    .toBodilessEntity();
            return Health.up()
                    .withDetail("url", baseUrl)
                    .build();
        } catch (RestClientException e) {
            return Health.down()
                    .withDetail("url", baseUrl)
                    .withDetail("error", e.getMessage())
                    .build();
        }
    }
}

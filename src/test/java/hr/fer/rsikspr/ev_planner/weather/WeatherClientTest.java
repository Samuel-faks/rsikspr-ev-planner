package hr.fer.rsikspr.ev_planner.weather;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.serviceUnavailable;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.RestClient;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;

/** Tests WeatherClient against WireMock (chapter 6.2): no Spring context, no real weather service. */
class WeatherClientTest {

    private static final double FALLBACK_C = 5;
    private static final Instant TIME = Instant.parse("2026-11-15T08:00:00Z");

    @RegisterExtension
    static WireMockExtension weather = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private WeatherClient client;

    @BeforeEach
    void setUp() {
        // the same RestClient (with the same timeouts) as in the application, only pointed at WireMock
        RestClient restClient = new WeatherConfig().weatherRestClient(RestClient.builder(), weather.baseUrl());
        client = new WeatherClient(restClient, FALLBACK_C);
    }

    @Test
    void returnsTemperatureFromService() {
        weather.stubFor(get(urlPathEqualTo("/v1/temperature"))
                .willReturn(okJson("""
                        {"lat":45.815,"lon":15.982,"time":"2026-11-15T08:00Z","temperatureC":4.2}
                        """)));

        double temperature = client.temperatureC(45.815, 15.982, TIME);

        assertThat(temperature).isEqualTo(4.2);
        weather.verify(getRequestedFor(urlPathEqualTo("/v1/temperature"))
                .withQueryParam("lat", equalTo("45.815"))
                .withQueryParam("lon", equalTo("15.982"))
                .withQueryParam("time", equalTo("2026-11-15T08:00:00Z")));
    }

    @Test
    void returnsFallbackOn503() {
        weather.stubFor(get(urlPathEqualTo("/v1/temperature"))
                .willReturn(serviceUnavailable()));

        assertThat(client.temperatureC(45.815, 15.982, TIME)).isEqualTo(FALLBACK_C);
    }

    @Test
    void returnsFallbackWhenServiceIsTooSlow() {
        // read timeout is 2 s, the service answers after 3 s
        weather.stubFor(get(urlPathEqualTo("/v1/temperature"))
                .willReturn(okJson("""
                        {"lat":45.815,"lon":15.982,"time":"2026-11-15T08:00Z","temperatureC":4.2}
                        """).withFixedDelay(3000)));

        assertThat(client.temperatureC(45.815, 15.982, TIME)).isEqualTo(FALLBACK_C);
    }

    @Test
    void returnsFallbackWhenBodyHasNoTemperature() {
        weather.stubFor(get(urlPathEqualTo("/v1/temperature"))
                .willReturn(okJson("{}")));

        assertThat(client.temperatureC(45.815, 15.982, TIME)).isEqualTo(FALLBACK_C);
    }
}

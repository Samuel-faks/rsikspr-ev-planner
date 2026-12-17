package hr.fer.rsikspr.ev_planner;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.jayway.jsonpath.JsonPath;

import hr.fer.rsikspr.ev_planner.station.StationLinkRepository;
import hr.fer.rsikspr.ev_planner.station.StationRepository;

/**
 * Chapter 6.1: the whole application against a real PostgreSQL 17 (Testcontainers) with
 * Flyway migrations, and WireMock instead of the weather service. Needs Docker running.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class EvPlannerIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @RegisterExtension
    static WireMockExtension weather = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void weatherProperties(DynamicPropertyRegistry registry) {
        registry.add("weather.base-url", weather::baseUrl);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private StationRepository stationRepository;

    @Autowired
    private StationLinkRepository stationLinkRepository;

    @Test
    void flywayImportsTheWholeGraph() {
        assertThat(stationRepository.count()).isEqualTo(654);
        assertThat(stationLinkRepository.count()).isEqualTo(58_418);
    }

    @Test
    void createVehicleThenTripThenReadTripBack() throws Exception {
        weather.stubFor(get(urlPathEqualTo("/v1/temperature"))
                .willReturn(okJson("""
                        {"lat":45.815,"lon":15.982,"time":"2026-11-15T08:00Z","temperatureC":4.2}
                        """)));

        // 1. POST vehicle -> 201
        String vehicleJson = mvc.perform(post("/api/v1/vehicles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Kompaktni EV", "batteryKwh": 60,
                                 "consumptionKwhPer100km": 18, "maxChargePowerKw": 150}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        Number vehicleId = JsonPath.read(vehicleJson, "$.id");

        // 2. POST trip S0001 -> S0177 -> 201, temperature comes from WireMock
        String tripJson = mvc.perform(post("/api/v1/trips")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"vehicleId": %d, "fromStationId": "S0001", "toStationId": "S0177",
                                 "startSocPercent": 80, "minSocPercent": 10,
                                 "departureTime": "2026-11-15T08:00:00Z"}
                                """.formatted(vehicleId.longValue())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.temperatureC").value(4.2))
                .andExpect(jsonPath("$.totalDistanceKm").value(492.5))
                .andExpect(jsonPath("$.stops", hasSize(2)))
                .andExpect(jsonPath("$.stops[0].stationId").value("S0591"))
                .andExpect(jsonPath("$.stops[1].stationId").value("S0585"))
                .andReturn().getResponse().getContentAsString();
        Number tripId = JsonPath.read(tripJson, "$.id");

        // 3. GET trip -> the same trip, now read from the database (including the stops)
        mvc.perform(MockMvcRequestBuilders.get("/api/v1/trips/{id}", tripId.longValue()))
                .andExpect(status().isOk())
                .andExpect(content().json(tripJson, JsonCompareMode.STRICT));
    }
}

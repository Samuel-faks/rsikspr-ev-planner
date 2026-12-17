package hr.fer.rsikspr.ev_planner.weather;

/**
 * Response of GET /v1/temperature, e.g.
 * {"lat":45.815,"lon":15.982,"time":"2026-11-15T08:00Z","temperatureC":4.2}
 */
public record WeatherResponse(double lat, double lon, String time, Double temperatureC) {
}

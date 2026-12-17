import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Lažni (mock) vremenski servis za laboratorijske vježbe.
 *
 * GET /v1/temperature?lat=45.81&lon=15.98&time=2026-11-15T08:00:00Z
 *   -> {"lat":45.81,"lon":15.98,"time":"2026-11-15T08:00:00Z","temperatureC":4.3}
 * GET /health -> {"status":"UP"}
 *
 * Temperatura se računa determinističkom formulom (geografska širina, dan u godini, sat),
 * pa isti upit uvijek daje isti odgovor.
 *
 * Varijable okoline:
 *   PORT        port (zadano 8090)
 *   DELAY_MS    fiksno kašnjenje svakog odgovora u ms (zadano 0)
 *   JITTER_MS   dodatno slučajno kašnjenje 0..JITTER_MS ms (zadano 0)
 *   ERROR_RATE  udio odgovora 503 Service Unavailable, 0.0-1.0 (zadano 0)
 *
 * Pokretanje bez Dockera (Java 21+):  java WeatherMock.java
 * Provjera zdravlja iz kontejnera:     java -cp /app WeatherMock healthcheck
 */
public class WeatherMock {

    private static final int PORT = intEnv("PORT", 8090);
    private static final int DELAY_MS = intEnv("DELAY_MS", 0);
    private static final int JITTER_MS = intEnv("JITTER_MS", 0);
    private static final double ERROR_RATE = Double.parseDouble(env("ERROR_RATE", "0"));

    public static void main(String[] args) throws IOException, InterruptedException {
        if (args.length > 0 && args[0].equals("healthcheck")) {
            System.exit(healthcheck());
        }
        HttpServer server = HttpServer.create(new InetSocketAddress(PORT), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/health", ex -> send(ex, 200, "{\"status\":\"UP\"}"));
        server.createContext("/v1/temperature", WeatherMock::temperature);
        server.start();
        System.out.printf("WeatherMock na portu %d (DELAY_MS=%d, JITTER_MS=%d, ERROR_RATE=%.2f)%n",
                PORT, DELAY_MS, JITTER_MS, ERROR_RATE);
    }

    private static void temperature(HttpExchange ex) throws IOException {
        if (!ex.getRequestMethod().equals("GET")) {
            send(ex, 405, problem(405, "Method Not Allowed", "Dozvoljena je samo metoda GET."));
            return;
        }
        sleep(DELAY_MS + (JITTER_MS > 0 ? ThreadLocalRandom.current().nextInt(JITTER_MS + 1) : 0));
        if (ThreadLocalRandom.current().nextDouble() < ERROR_RATE) {
            send(ex, 503, problem(503, "Service Unavailable", "Vremenski servis je privremeno nedostupan."));
            return;
        }
        Map<String, String> q = query(ex.getRequestURI());
        double lat, lon;
        try {
            lat = Double.parseDouble(q.get("lat"));
            lon = Double.parseDouble(q.get("lon"));
        } catch (NullPointerException | NumberFormatException e) {
            send(ex, 400, problem(400, "Bad Request", "Parametri lat i lon su obavezni i moraju biti brojevi."));
            return;
        }
        if (lat < -90 || lat > 90 || lon < -180 || lon > 180) {
            send(ex, 400, problem(400, "Bad Request", "lat mora biti u [-90, 90], a lon u [-180, 180]."));
            return;
        }
        OffsetDateTime time;
        try {
            time = parseTime(q.get("time"));
        } catch (DateTimeParseException e) {
            send(ex, 400, problem(400, "Bad Request", "Parametar time mora biti u formatu ISO-8601, npr. 2026-11-15T08:00:00Z."));
            return;
        }
        double t = 13.0 - 1.5 * (lat - 44.0)
                + 11.0 * Math.cos(2 * Math.PI * (time.getDayOfYear() - 200) / 365.0)
                + 4.0 * Math.cos(2 * Math.PI * (time.getHour() - 15) / 24.0);
        String body = String.format(Locale.ROOT,
                "{\"lat\":%s,\"lon\":%s,\"time\":\"%s\",\"temperatureC\":%.1f}", lat, lon, time, t);
        send(ex, 200, body);
    }

    private static OffsetDateTime parseTime(String value) {
        if (value == null || value.isBlank()) {
            return OffsetDateTime.now().withNano(0);
        }
        try {
            return OffsetDateTime.parse(value);
        } catch (DateTimeParseException e) {
            // bez vremenske zone: smatra se UTC
            return LocalDateTime.parse(value).atOffset(java.time.ZoneOffset.UTC);
        }
    }

    private static Map<String, String> query(URI uri) {
        Map<String, String> result = new HashMap<>();
        String raw = uri.getRawQuery();
        if (raw == null) {
            return result;
        }
        for (String pair : raw.split("&")) {
            int i = pair.indexOf('=');
            if (i > 0) {
                result.put(URLDecoder.decode(pair.substring(0, i), StandardCharsets.UTF_8),
                        URLDecoder.decode(pair.substring(i + 1), StandardCharsets.UTF_8));
            }
        }
        return result;
    }

    private static String problem(int status, String title, String detail) {
        return String.format("{\"type\":\"about:blank\",\"title\":\"%s\",\"status\":%d,\"detail\":\"%s\"}",
                title, status, detail);
    }

    private static void send(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type",
                status >= 400 ? "application/problem+json" : "application/json");
        ex.sendResponseHeaders(status, bytes.length);
        try (var out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static int healthcheck() {
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + PORT + "/health"))
                    .timeout(Duration.ofSeconds(2)).build();
            return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() == 200 ? 0 : 1;
        } catch (Exception e) {
            return 1;
        }
    }

    private static void sleep(int ms) {
        if (ms <= 0) {
            return;
        }
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static int intEnv(String name, int fallback) {
        return Integer.parseInt(env(name, String.valueOf(fallback)));
    }
}

# Vremenski servis (mock)

Lažni vremenski servis koji koristite od 2. labosa. Vraća temperaturu za zadanu lokaciju i
vrijeme. Temperatura se računa formulom (geografska širina, dan u godini, sat), pa isti upit
uvijek daje isti odgovor. Servis ne treba internet.

## API

```
GET /v1/temperature?lat=45.815&lon=15.982&time=2026-11-15T08:00:00Z
```

```json
{"lat":45.815,"lon":15.982,"time":"2026-11-15T08:00Z","temperatureC":4.2}
```

| Parametar | Obavezan | Opis |
|---|---|---|
| `lat` | da | geografska širina, −90 do 90 |
| `lon` | da | geografska dužina, −180 do 180 |
| `time` | ne | ISO-8601 (npr. `2026-11-15T08:00:00Z`); bez zone smatra se UTC; ako ga nema, uzima se trenutno vrijeme |

Pogreške su u obliku `application/problem+json`: `400` za neispravne parametre, `503` kada
servis "namjerno" ne radi (vidi `ERROR_RATE`).

`GET /health` vraća `{"status":"UP"}`.

## Postavke (varijable okoline)

| Varijabla | Zadano | Opis |
|---|---|---|
| `PORT` | `8090` | port |
| `DELAY_MS` | `0` | fiksno kašnjenje svakog odgovora u milisekundama |
| `JITTER_MS` | `0` | dodatno slučajno kašnjenje od 0 do `JITTER_MS` ms |
| `ERROR_RATE` | `0` | udio odgovora `503`, od `0.0` do `1.0` |

## Pokretanje

Kopirajte ovaj direktorij u svoj repozitorij kao `weather-mock/`.

U `compose.yaml`:

```yaml
  weather:
    build: ./weather-mock
    environment:
      DELAY_MS: 50
      JITTER_MS: 50
      ERROR_RATE: 0.0
```

Slika već ima `HEALTHCHECK`, pa drugi servisi mogu čekati na nju s
`depends_on: weather: condition: service_healthy`.

Samostalno, bez Compose:

```bash
docker build -t weather-mock ./weather-mock
docker run --rm -p 8090:8090 -e DELAY_MS=200 -e ERROR_RATE=0.1 weather-mock
curl "http://localhost:8090/v1/temperature?lat=45.815&lon=15.982&time=2026-11-15T08:00:00Z"
```

Bez Dockera (Java 21+): `java WeatherMock.java`

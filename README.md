# rsikspr-ev-planner

Planer putovanja električnim vozilom (RSIKSPR, 1. i 2. laboratorijska vježba).
Spring Boot 4, Java 25, PostgreSQL 17, Flyway, JGraphT, Docker Compose.

Aplikacija za zadano vozilo, polaznu i odredišnu punionicu i stanje baterije izračuna najbržu
rutu s punjenjima (Dijkstra na grafu punionica, formule F1–F8) i spremi je u bazu.
Temperaturu na polaznoj punionici u vrijeme polaska dohvaća iz vremenskog servisa.

## Preduvjeti

- Docker (Docker Desktop na Windowsima) – dovoljan za pokretanje cijelog sustava
- JDK 25 – samo za lokalni razvoj i testove (`JAVA_HOME` mora pokazivati na JDK 25)

## Pokretanje cijelog sustava (Docker)

Iz korijena projekta (gdje je `compose.yaml`):

```bash
docker compose up -d --build   # izgradi slike (ako su se promijenile) i pokreni sve servise
docker compose ps              # stanje servisa: sva tri moraju biti (healthy)
docker compose logs -f app     # zapisi aplikacije (Ctrl+C za izlaz)
docker compose down            # zaustavi i obriši kontejnere (podaci ostaju u volumenu)
docker compose down -v         # obriši i volumen: prazna baza pri sljedećem pokretanju
```

Prvo pokretanje traje nekoliko minuta (preuzimanje slika i ovisnosti, izgradnja JAR-a).
Aplikacija se pokreće tek kada su baza i vremenski servis zdravi
(`depends_on` s `condition: service_healthy`), a sama je zdrava kada
`/actuator/health/readiness` vrati 200. Zatim radi na <http://localhost:8080>.

| Servis | Slika | Port na računalu | Napomena |
|---|---|---|---|
| `db` | `postgres:17` | `15432` | volumen `db-data`; baza, korisnik i lozinka su `evplanner` |
| `weather` | `build: ./weather-mock` | `8090` | lažni vremenski servis, `DELAY_MS: 50`, `JITTER_MS: 50`, `ERROR_RATE: 0.0` |
| `app` | `build: .` | `8080` | ova aplikacija |

Unutar Docker mreže servisi se spajaju preko imena servisa, a ne `localhost`
(u kontejneru je `localhost` sam kontejner). Adrese se aplikaciji zadaju varijablama okoline
u `compose.yaml`, a Spring Boot ih sam preslikava na postavke:

| Varijabla okoline | Postavka | Vrijednost u Dockeru | Vrijednost za lokalni razvoj (`application.properties`) |
|---|---|---|---|
| `SPRING_DATASOURCE_URL` | `spring.datasource.url` | `jdbc:postgresql://db:5432/evplanner` | `jdbc:postgresql://localhost:15432/evplanner` |
| `SPRING_DATASOURCE_USERNAME`, `..._PASSWORD` | `spring.datasource.username`, `.password` | `evplanner` | `evplanner` |
| `WEATHER_BASE_URL` | `weather.base-url` | `http://weather:8090` | `http://localhost:8090` |

PostgreSQL je na računalu mapiran na **`15432`** (ne 5432) jer na računalu već radi lokalni
PostgreSQL. Unutar Docker mreže baza i dalje sluša na `db:5432`.

### Slika aplikacije

`Dockerfile` ima dvije faze:

1. **build** (`eclipse-temurin:25-jdk`, `--platform=$BUILDPLATFORM`) – kopira Gradle wrapper,
   `build.gradle` i `settings.gradle`, u zasebnom koraku preuzme ovisnosti
   (`./gradlew dependencies`), pa tek onda kopira `src/` i izgradi JAR (`bootJar -x test`).
   Promjena koda zato ne poništava sloj s ovisnostima (u izgradnji je `CACHED`).
2. **runtime** (`eclipse-temurin:25-jre`) – samo JAR iz prve faze, bez naredbi `RUN`;
   aplikacija radi kao korisnik `nobody`, a ne kao root (`docker compose exec app id`).

```bash
docker build -t ev-planner .
docker image ls ev-planner
```

**Veličina slike: 598 MB** (`docker image ls`, stupac DISK USAGE; komprimirano 176 MB,
stupac CONTENT SIZE).

## Lokalni razvoj

Za razvoj se u Dockeru pokreću samo baza i vremenski servis, a aplikacija iz IDE-a:

```bash
docker compose stop app            # ako radi aplikacija iz Dockera (oslobodi port 8080)
docker compose up -d db weather    # samo baza i vremenski servis
./gradlew bootRun                  # Windows: gradlew.bat bootRun (ili EvPlannerApplication u IDE-u)
```

Aplikacija tada koristi vrijednosti iz `application.properties` (`localhost:15432` i
`localhost:8090`). Aplikacija radi na <http://localhost:8080>.

Shemu stvara Flyway pri pokretanju aplikacije:

- `V1__graph.sql` – punionice (`station`, 654) i veze (`station_link`, 58.418), zadano
- `V2__init.sql` – vozila (`vehicle`), putovanja (`trip`) i zaustavljanja (`trip_stop`)

## Vremenski servis

Pri izračunu putovanja aplikacija poziva
`GET {weather.base-url}/v1/temperature?lat=&lon=&time=` za polaznu punionicu i vrijeme polaska
(`WeatherClient`, `RestClient` s ograničenjima: spajanje 1 s, čitanje 2 s). Dobivena temperatura
određuje faktor F1 za cijeli put i vraća se u odgovoru (`temperatureC`).

Ako servis ne odgovori (5xx, istek vremena, ne može se spojiti), klijent u log zapiše
upozorenje (WARN) s razlogom i vrati **zamjensku temperaturu** `weather.fallback-temperature-c`
(zadano 5 °C). Korisnik i dalje dobiva 201.

Ručna provjera: u `compose.yaml` servisu `weather` postavite `ERROR_RATE: 1.0`,
pokrenite `docker compose up -d weather` i isplanirajte put (`temperatureC` je 5.0).
Nakon provjere vratite `ERROR_RATE: 0.0`.

## Adrese

Isto za Docker i za lokalni razvoj:

- **Swagger UI:** <http://localhost:8080/swagger-ui.html>
- OpenAPI opis: <http://localhost:8080/v3/api-docs>
- Zdravlje: <http://localhost:8080/actuator/health> i <http://localhost:8080/actuator/health/readiness> (vidi [Provjere zdravlja](#provjere-zdravlja))

Primjeri svih poziva, uključujući pogreške, su u [`http/ev-planner.http`](http/ev-planner.http)
(IntelliJ HTTP klijent ili VS Code REST Client).

## Provjere zdravlja

| Endpoint | Što sadrži | Za koga |
|---|---|---|
| `/actuator/health` | sve provjere: `db`, `weather`, `diskSpace`, `readinessState`… | ljudi i nadzor |
| `/actuator/health/readiness` | samo `readinessState` i `db` | Compose healthcheck (kasnije HAProxy) |

Vremenski servis namjerno **nije** u readiness grupi
(`management.endpoint.health.group.readiness.include=readinessState,db`).
Kada ne radi, aplikacija i dalje planira putovanja sa zamjenskom temperaturom
(`weather.fallback-temperature-c`, 5 °C), pa je spremna primati zahtjeve.
Bez baze ne može raditi ništa, pa je baza u grupi i njezin ispad aplikaciju čini nespremnom.

| Stanje | `/actuator/health` | `/actuator/health/readiness` |
|---|---|---|
| sve radi | `UP` (200) | `UP` (200) |
| `docker compose stop weather` | `DOWN` (503), `weather: DOWN` | `UP` (200) |
| `docker compose stop db` | `DOWN` (503), `db: DOWN` | `DOWN` (503) |

## API

| Operacija | Opis |
|---|---|
| `POST /api/v1/vehicles` | kreira vozilo, vraća 201 i `Location` |
| `GET /api/v1/vehicles/{id}` | dohvaća vozilo |
| `GET /api/v1/stations?page=&size=` | popis punionica s paginacijom (poredano po id, `size` ≤ 200) |
| `GET /api/v1/stations/{id}` | dohvaća punionicu |
| `POST /api/v1/trips` | izračuna i spremi putovanje, vraća 201 i `Location` |
| `GET /api/v1/trips/{id}` | dohvaća spremljeno putovanje |

Pogreške se vraćaju kao `application/problem+json` (ProblemDetail):
400 neispravan zahtjev (navedena su neispravna polja), 404 resurs ne postoji,
422 odredište nije dostižno.

## Testovi

```bash
./gradlew test            # Windows: gradlew.bat test
```

**Docker mora biti pokrenut** (integracijski test pokreće PostgreSQL u kontejneru).
Baza i vremenski servis iz `compose.yaml` ne trebaju biti pokrenuti.

Testovi bez Dockera:

- `FormulasTest` – formule F1–F8 na primjeru iz tablice 7.2
- `TripPlannerTest` – planer na `src/test/resources/test-graph.json`, svih 5 primjera iz tablice 7.3
- `VehicleControllerTest`, `StationControllerTest`, `TripControllerTest` – `@WebMvcTest`
  s `@MockitoBean`, uspješni i neuspješni scenariji (201, 400, 404, 422)
- `WeatherClientTest` – klijent vremenskog servisa protiv WireMocka: normalan odgovor (4,2 °C i
  provjera parametara `lat`, `lon`, `time`), 503, sporiji odgovor od 2 s i odgovor bez temperature
  (zamjenska temperatura 5 °C)

Test s Dockerom:

- `EvPlannerIntegrationTest` – `@SpringBootTest` s PostgreSQL 17 u kontejneru (Testcontainers,
  `@ServiceConnection`) i WireMockom umjesto vremenskog servisa (`@DynamicPropertySource`).
  Provjerava da Flyway uveze 654 punionice i 58.418 veza, te POST vozila → POST putovanja
  S0001 → S0177 (201) → GET putovanja vraća isto putovanje sa zaustavljanjima iz baze.

## Struktura

```
src/main/java/hr/fer/rsikspr/ev_planner/
├── error/     ProblemDetail obrada pogrešaka (GlobalExceptionHandler)
├── planner/   Formulas i TripPlanner – izračun rute, bez Springa i baze
├── station/   punionice i veze (samo čitanje)
├── trip/      putovanja i zaustavljanja
├── vehicle/   vozila
└── weather/   klijent vremenskog servisa (WeatherClient) i provjera zdravlja (WeatherHealthIndicator)

weather-mock/  lažni vremenski servis (Dockerfile i kod), gradi ga compose.yaml
Dockerfile     slika aplikacije u dvije faze
compose.yaml   db, weather i app
```

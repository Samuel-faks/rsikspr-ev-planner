# Faza prevođenja radi na platformi računala koje gradi sliku (brzo i na Apple Siliconu),
# a samo završna faza je za ciljnu platformu (npr. --platform linux/amd64).
FROM --platform=$BUILDPLATFORM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY WeatherMock.java .
RUN javac -d /app WeatherMock.java

# Završna faza nema naredbi RUN, pa se slika za drugu platformu gradi bez emulacije.
FROM eclipse-temurin:25-jre
COPY --from=build /app /app
# korisnik nobody već postoji u slici
USER nobody
ENV PORT=8090
EXPOSE 8090
HEALTHCHECK --interval=10s --timeout=3s --start-period=5s --retries=3 \
  CMD ["java", "-cp", "/app", "WeatherMock", "healthcheck"]
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-cp", "/app", "WeatherMock"]

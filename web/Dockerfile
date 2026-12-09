# Baut und startet die Website "Offene Bestellungen".
# Wird über docker-compose.yml gebaut (Build-Kontext ist der Repo-Ordner).

FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY gradlew ./
COPY gradle ./gradle
COPY web ./web
RUN chmod +x gradlew && ./gradlew -p web --no-daemon -q installDist

FROM eclipse-temurin:21-jre
ENV TZ=Europe/Berlin \
    DATA_DIR=/data \
    PORT=8080
RUN useradd --system --uid 10001 --home /app app && mkdir -p /data && chown app /data
COPY --from=build /src/web/build/install/offene-bestellungen-web /app
USER app
VOLUME /data
EXPOSE 8080
CMD ["/app/bin/offene-bestellungen-web"]

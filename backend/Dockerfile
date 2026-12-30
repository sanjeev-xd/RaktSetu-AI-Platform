FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml ./
COPY src/main/ src/main/
RUN mvn -B -ntp -Dmaven.test.skip=true package \
    && cp target/raktsetu-ai-backend-*.jar /app.jar \
    && java -Djarmode=tools -jar /app.jar extract --destination /runtime \
    && test -s /runtime/app.jar && test -d /runtime/lib

FROM eclipse-temurin:21-jre-jammy
RUN apt-get update \
    && apt-get install -y --no-install-recommends ca-certificates fontconfig libfreetype6 fonts-dejavu-core fonts-noto-core \
    && fc-cache -f \
    && fc-list :lang=hi | grep -q 'Noto.*Devanagari' \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --gid 10001 raktsetu \
    && useradd --uid 10001 --gid 10001 --create-home --shell /usr/sbin/nologin raktsetu
WORKDIR /opt/raktsetu
# Load dependencies from the regular JVM classpath on every cold boot.
COPY --from=build /runtime/ ./
COPY container/start.sh ./start.sh
RUN sed -i 's/\r$//' start.sh && chmod 0555 start.sh && chmod 0444 app.jar
ENV PORT=10000 NEON_CA_FILE=/etc/ssl/certs/ca-certificates.crt
USER 10001:10001
EXPOSE 10000
ENTRYPOINT ["/opt/raktsetu/start.sh"]

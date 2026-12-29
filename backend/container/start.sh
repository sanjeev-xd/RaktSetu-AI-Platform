#!/bin/sh
set -eu
fail() { echo "Invalid or missing container setting: $1" >&2; exit 1; }

profiles=prod
demo=true
case "${RAKTSETU_DEPLOYMENT_MODE-synthetic-demo}" in
  synthetic-demo) ;;
  pilot)
    profiles=prod,pilot
    demo=false
    ;;
  *) fail RAKTSETU_DEPLOYMENT_MODE ;;
esac

case "$PORT" in ''|*[!0-9]*) fail PORT ;; esac
[ "$PORT" -ge 1 ] && [ "$PORT" -le 65535 ] || fail PORT
[ "${SPRING_PROFILES_ACTIVE:-$profiles}" = "$profiles" ] || fail SPRING_PROFILES_ACTIVE
[ -r "$NEON_CA_FILE" ] || fail NEON_CA_FILE
if [ "$demo" = true ]; then
[ "${DB_USERNAME:-}" = raktsetu_persistent_app ] || fail DB_USERNAME
# Driver URL options can override TLS properties. Accept only a bare demo URL.
case "${DB_URL:-}" in
  jdbc:postgresql://*/raktsetu_demo)
    host=${DB_URL#jdbc:postgresql://}
    host=${host%/raktsetu_demo}
    case "$host" in ''|*[!a-zA-Z0-9.:-]*) fail DB_URL ;; esac ;;
  *) fail DB_URL ;;
esac
fi
for origin in "${APP_CORS_ALLOWED_ORIGINS:-}" "${RAKTSETU_AI_SERVICE_BASEURL:-}"; do
    case "$origin" in https://?*) ;; *) fail HTTPS_ORIGIN ;; esac
    case "${origin#https://}" in *[!a-zA-Z0-9.-]*) fail HTTPS_ORIGIN ;; esac
done
: "${DB_PASSWORD:?required}" "${JWT_SECRET_BASE64:?required}" "${RAKTSETU_AI_SERVICE_TOKEN:?required}"
: "${APP_ASSISTANCE_CONTACT_KEY:?required}" "${APP_ASSISTANCE_TRACKING_KEYS:?required}"
[ "${#RAKTSETU_AI_SERVICE_TOKEN}" -ge 32 ] || fail RAKTSETU_AI_SERVICE_TOKEN

exec java -Xms48m -Xmx192m -XX:+UseSerialGC -XX:ActiveProcessorCount=1 \
    -XX:TieredStopAtLevel=1 -XX:ReservedCodeCacheSize=48m -XX:MaxDirectMemorySize=32m \
    -XX:+ExitOnOutOfMemoryError -Djava.awt.headless=true -jar /opt/raktsetu/app.jar \
    --spring.profiles.active="$profiles" --spring.sql.init.mode=never --server.address=0.0.0.0 --server.port="$PORT" \
    --spring.jpa.hibernate.ddl-auto=validate --server.shutdown=graceful \
    --app.synthetic-demo="$demo" --server.forward-headers-strategy=none \
    --server.error.include-message=never --server.error.include-stacktrace=never \
    --server.tomcat.threads.max=12 --server.tomcat.threads.min-spare=2 \
    --server.tomcat.max-connections=64 --server.tomcat.accept-count=24 \
    --spring.datasource.hikari.maximum-pool-size=3 --spring.datasource.hikari.minimum-idle=0 \
    --spring.datasource.hikari.idle-timeout=60000 --spring.datasource.hikari.keepalive-time=0 \
    --spring.datasource.hikari.data-source-properties.sslmode=verify-full \
    --spring.datasource.hikari.data-source-properties.sslrootcert="$NEON_CA_FILE" \
    --raktsetu.experimental-ai.enabled=true \
    --app.rewards.certificates=true --app.assistance.enabled=true

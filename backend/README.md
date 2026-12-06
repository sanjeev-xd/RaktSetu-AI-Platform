# Spring Boot backend

The backend serves the RaktSetu HTTP API on port 1477. Use Java 21 and the
checked-in Maven wrapper. See the [developer setup](../docs/development.md)
for environment configuration and startup and the [database guide](../database/README.md)
for schema dependencies.

Run `./mvnw.cmd test` on Windows or `./mvnw test` on Unix for the offline
suite. The PostgreSQL test profile requires a separately prepared isolated
database. Use the root launcher for the accepted Windows rehearsal workflow.

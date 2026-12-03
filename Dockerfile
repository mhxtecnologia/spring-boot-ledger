# syntax=docker/dockerfile:1
# Build em duas etapas: o JDK e o Gradle ficam na primeira; a imagem final só leva o JRE.

FROM gradle:9.9.3-jdk25 AS build
WORKDIR /src
COPY settings.gradle.kts build.gradle.kts ./
COPY gradle ./gradle
# Baixa as dependências numa camada própria, reaproveitada enquanto o build não mudar.
RUN gradle dependencies --no-daemon -q > /dev/null
COPY src ./src
RUN gradle bootJar --no-daemon -q \
 && java -Djarmode=tools -jar build/libs/spring-boot-ledger-*.jar extract --destination /out

FROM eclipse-temurin:25-jre-alpine
RUN addgroup -S -g 10001 ledger && adduser -S -u 10001 -G ledger ledger
WORKDIR /app
# Bibliotecas antes do código: uma mudança no código não invalida a camada das bibliotecas.
COPY --from=build /out/lib ./lib
COPY --from=build /out/spring-boot-ledger-*.jar ./app.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]

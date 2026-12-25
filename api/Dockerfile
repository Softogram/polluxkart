# The API as one image, for your own machine and for the servers.
# The names of the images below hold only the main version, so each build takes the newest repaired one.

FROM eclipse-temurin:25-jdk AS build
# Without it, mvnw fetches Maven in another format, which does not have the checksum that we wrote down.
# Only this step of the build uses it, and it never reaches a server, so the newest one is right.
# hadolint ignore=DL3008
RUN apt-get update -q && apt-get install -qy --no-install-recommends unzip && rm -rf /var/lib/apt/lists/*
WORKDIR /api
COPY . .
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q -DskipTests package
# Libraries and our own code apart, so that a release sends only what changed.
RUN java -Djarmode=tools -jar app/target/app-*.jar extract --layers --launcher --destination /layers

FROM eclipse-temurin:25-jre AS runtime
# The repairs of the system that its makers published after the base was made. make images builds this
# step anew for each release, so a known hole with a repair never waits for the next base.
RUN apt-get update -q && apt-get upgrade -qy && rm -rf /var/lib/apt/lists/*
WORKDIR /api
COPY --from=build /layers/dependencies/ ./
COPY --from=build /layers/spring-boot-loader/ ./
COPY --from=build /layers/snapshot-dependencies/ ./
COPY --from=build /layers/application/ ./
# Where your own machine keeps the PDFs of the invoices, for the API's own user. A server keeps them at Amazon.
RUN install -d -m 700 -o 10001 -g 10001 /var/invoices
# Not the administrator, so a break-in stays small.
USER 10001
EXPOSE 8080
# bash asks by itself, because the image has no curl.
HEALTHCHECK --interval=5s --timeout=6s --start-period=60s --retries=3 \
  CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8081 && printf 'GET /actuator/health/readiness HTTP/1.0\\r\\n\\r\\n' >&3 && grep -q '^HTTP/1.1 200' <&3"]
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]

# Build stage: GraalVM 25 compiles the service to a fully static executable, linked against
# musl, so the final image needs no C library at all. Never shipped.
# The code targets Java 21 (see build.gradle.kts); Spring Boot 4 needs GraalVM 25 for native.
FROM ghcr.io/graalvm/native-image-community:25-muslib@sha256:bd08fee5f6effb210e829f434e5b5341d9b5b321ddc47363a241853723c810eb AS build
ENV NATIVE_IMAGE_OPTIONS="--static --libc=musl"
WORKDIR /src
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle/ gradle/
COPY src/ src/
# Tests run in CI's build job, on the JVM; this stage only compiles.
RUN --mount=type=cache,target=/root/.gradle \
    ./gradlew --no-daemon -q nativeCompile \
 && cp build/native/nativeCompile/fx-aggregator /fx-aggregator

# Final stage: distroless static (no C library, no OpenSSL, no shell) and the executable.
FROM gcr.io/distroless/static-debian13:nonroot@sha256:8ce6dd87e9823c5b48dcfb2c8604714ccb351ce59607327bcc4957448da279b5
COPY --from=build /fx-aggregator /app/fx-aggregator
ENV KEYCARD_ZONE=https://jqp41bege1awcemf8tlvo5o97c.keycard.cloud
USER 65532:65532
EXPOSE 8080
ENTRYPOINT ["/app/fx-aggregator"]

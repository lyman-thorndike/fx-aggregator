# Build stage: GraalVM 25 compiles the service to a native executable. Never shipped.
# The code targets Java 21 (see build.gradle.kts); Spring Boot 4 needs GraalVM 25 for native.
FROM ghcr.io/graalvm/native-image-community:25@sha256:0d936f32bb8acb5bc60c41b33e05f064d7a6aaf36b726538296c54949bd4a3c0 AS build
WORKDIR /src
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle/ gradle/
COPY src/ src/
# Tests run in CI's build job, on the JVM; this stage only compiles.
RUN --mount=type=cache,target=/root/.gradle \
    ./gradlew --no-daemon -q nativeCompile \
 && cp build/native/nativeCompile/fx-aggregator /fx-aggregator

# Final stage: distroless glibc base and the executable, nothing else.
FROM gcr.io/distroless/base-debian13:nonroot@sha256:90ec1ffea069bc956aefca8e868eaf22db7126950e25fc63913c07a5c518ec75
COPY --from=build /fx-aggregator /app/fx-aggregator
USER 65532:65532
EXPOSE 8080
ENTRYPOINT ["/app/fx-aggregator"]

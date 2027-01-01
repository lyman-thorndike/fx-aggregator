plugins {
	java
	id("org.springframework.boot") version "4.2.1"
	id("io.spring.dependency-management") version "1.1.7"
	id("org.graalvm.buildtools.native") version "1.1.21"
}

group = "com.lymanthorndike"
version = "1.0.0-SNAPSHOT"

// Compile for Java 21 with whatever JDK runs Gradle (21 or newer), rather than a
// toolchain: the dev shell supplies JDK 21, and the container build uses GraalVM 25,
// which Spring Boot 4 needs for native images.
tasks.withType<JavaCompile> {
	options.release = 21
}

repositories {
	mavenCentral()
}

dependencies {
	implementation("com.launchdarkly:launchdarkly-java-server-sdk:7.20.0")
	implementation("org.springframework.boot:spring-boot-starter-actuator")
	implementation("org.springframework.boot:spring-boot-starter-webmvc")
	testImplementation("org.springframework.boot:spring-boot-starter-actuator-test")
	testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
	testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test> {
	systemProperty("flags.offline", "true")
	useJUnitPlatform()
}

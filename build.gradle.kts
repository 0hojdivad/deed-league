import org.springframework.boot.gradle.plugin.SpringBootPlugin

plugins {
    java
    id("org.springframework.boot") version "4.2.0"
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

// The `dev` source set holds what `./gradlew bootRun` needs on top of the application: the embedded
// PostgreSQL for local development and the development sign-in. It is never packaged into the jar.
// @spec PLAT-BUILD-002, ACCT-DEV-001
val dev: SourceSet by sourceSets.creating

dependencies {
    implementation(platform(SpringBootPlugin.BOM_COORDINATES))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-security-oauth2-client")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-database-postgresql")
    implementation("org.springframework.boot:spring-boot-starter-session-jdbc")
    runtimeOnly("org.postgresql:postgresql")

    // Embedded PostgreSQL 18 for local development (dev source set) and tests; the tests start
    // their own in a temporary directory (src/test/java/deedleague/support/TestDatabase.java).
    // @spec PLAT-DB-009, PLAT-DB-010
    val embeddedPostgres = "io.zonky.test:embedded-postgres:2.2.3"
    val postgresBinaries = "io.zonky.test.postgres:embedded-postgres-binaries-bom:18.7.0"
    "devImplementation"(platform(SpringBootPlugin.BOM_COORDINATES))
    "devImplementation"(platform(postgresBinaries))
    "devImplementation"(embeddedPostgres)
    "devImplementation"("org.springframework.boot:spring-boot")
    // The development sign-in (ACCT-DEV) builds on the application's own classes and starters.
    "devImplementation"(sourceSets.main.get().output)
    "devImplementation"("org.springframework.boot:spring-boot-starter-webmvc")
    "devImplementation"("org.springframework.boot:spring-boot-starter-security-oauth2-client")
    "devImplementation"("org.springframework.boot:spring-boot-starter-jdbc")
    testImplementation(platform(postgresBinaries))
    testImplementation(embeddedPostgres)

    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.yaml:snakeyaml:2.4")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    // Browser tests of the web client, driving the installed Chrome (no browser download).
    testImplementation("com.microsoft.playwright:playwright:1.65.2")
    // The tests call the dev database classes directly, but must not pick up their Spring
    // registration, so only the compiled classes are added (PLAT-DB-010).
    testImplementation(files(dev.output.classesDirs))
}

// Build exactly one jar: the executable Spring Boot jar.
// @spec PLAT-BUILD-001
tasks.jar {
    enabled = false
}

// `./gradlew bootRun` runs the application with the dev source set, so the embedded database starts
// when no SPRING_DATASOURCE_URL is set (PLAT-DB-003).
tasks.bootRun {
    classpath(dev.runtimeClasspath)
}

// The infrastructure tests read files outside the source sets; declare them as inputs so a change
// to them re-runs the tests instead of leaving them up to date.
tasks.withType<Test>().configureEach {
    inputs.dir("infra").withPropertyName("infra")
    inputs.file(".env.example").withPropertyName("envExample")
    // The jar tests inspect and run the built application jar.
    dependsOn(tasks.bootJar)
    systemProperty("deedleague.jar", tasks.bootJar.get().archiveFile.get().asFile.absolutePath)
    // The development sign-in tests start the application with the dev source set's registration
    // (ACCT-DEV-002), which the shared test contexts must not load (PLAT-DB-010).
    dependsOn(tasks.named("processDevResources"))
    systemProperty("deedleague.dev-resources", dev.output.resourcesDir!!.absolutePath)
    // Tests never read a developer's .env file (PLAT-CONF-006).
    systemProperty("deedleague.dotenv.enabled", "false")
    // Playwright uses the installed Chrome and must never download browsers.
    environment("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")
}

// Tests tagged "aws" call the real AWS API and need credentials, so they run only via `awsTest`.
tasks.test {
    useJUnitPlatform {
        excludeTags("aws")
    }
}

val awsTest by tasks.registering(Test::class) {
    description = "Runs tests that call the real AWS API (needs AWS credentials)."
    group = "verification"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform {
        includeTags("aws")
    }
}

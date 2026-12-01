plugins {
    java
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.yaml:snakeyaml:2.4")
}

// The infrastructure tests read files outside the source sets; declare them as inputs so a change
// to them re-runs the tests instead of leaving them up to date.
tasks.withType<Test>().configureEach {
    inputs.dir("infra").withPropertyName("infra")
    inputs.file(".env.example").withPropertyName("envExample")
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

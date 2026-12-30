// Независимый запуск тестов ядра на машине без Android SDK.
plugins {
    kotlin("jvm") version "2.1.10"
    jacoco
}

repositories { mavenCentral() }

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.1")
    testImplementation("junit:junit:4.13.2")
}

kotlin {
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    sourceSets.main {
        kotlin.srcDir("../../app/src/main/java")
        kotlin.include("**/domain/**", "**/application/**")
    }
    sourceSets.test {
        kotlin.srcDir("../../app/src/test/java")
        kotlin.include("**/CoreTest.kt", "**/TransferTest.kt")
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

jacoco { toolVersion = "0.8.13" }

tasks.jacocoTestReport {
    dependsOn(tasks.test)
    reports {
        xml.required.set(true)
        html.required.set(true)
    }
}

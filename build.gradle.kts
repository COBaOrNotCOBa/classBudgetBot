plugins {
    alias(libs.plugins.kotlinJvm)
}

group = "org.balanceclass"
version = "1.0-SNAPSHOT"

allprojects {
    repositories {
        mavenCentral()
        maven("https://jitpack.io")
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    testImplementation(libs.kotlinTest)
}

tasks.test {
    useJUnitPlatform()
}

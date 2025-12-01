plugins {
    alias(libs.plugins.kotlinJvm)
}

dependencies {
    testImplementation(libs.kotlinTest)

    implementation(libs.kotlinStdlib)

    implementation(libs.googleApiClient)
    implementation(libs.googleSheets)
    implementation(libs.googleAuthOauth2Http)
}

tasks.test {
    useJUnitPlatform()
}

kotlin {
    jvmToolchain(21)
}

plugins {
    alias(libs.plugins.kotlinJvm)
    application
}

dependencies {
    testImplementation(libs.kotlinTest)

    implementation(libs.kotlinStdlib)

    implementation(libs.kotlinTelegramBot)

    implementation(libs.zxingCore)
    implementation(libs.zxingJavase)

    implementation(libs.retrofit)
    implementation(libs.okhttp)

    implementation(project(":core"))
}

tasks.test {
    useJUnitPlatform()
}

kotlin {
    jvmToolchain(21)
}

application {
    mainClass.set("bot.MainKt")
}

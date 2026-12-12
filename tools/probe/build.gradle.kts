plugins {
    kotlin("jvm") version "2.4.21"
    application
}
dependencies {
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.27.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
kotlin { jvmToolchain(21) }
application { mainClass.set("ProbeKt") }

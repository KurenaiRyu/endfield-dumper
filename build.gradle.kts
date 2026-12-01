plugins {
    kotlin("jvm") version "2.4.20"
}

group = "moe.kurenai.endfield.dumper"
version = "1.0-SNAPSHOT"

repositories {
    mavenCentral()
    maven { url = uri("https://jitpack.io") }
}

dependencies {
    implementation(libs.okio)

    //logging
    implementation(libs.bundles.log)
    implementation(libs.diruptor)
    implementation(libs.unitykt)

    testImplementation(kotlin("test"))
}

kotlin {
    jvmToolchain(26)
}

tasks.test {
    useJUnitPlatform()
}
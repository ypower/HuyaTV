import java.util.Properties

plugins {
    kotlin("jvm") version "2.3.0"
    application
}
val releaseVersion=Properties().apply {file("../version.properties").inputStream().use {load(it)}}
version=releaseVersion.getProperty("versionName")
tasks.named<Jar>("jar") {archiveFileName.set("HuyaTV.jar")}
tasks.processResources {from("../version.properties")}

kotlin {
    jvmToolchain(17)
    sourceSets.main {
        kotlin.srcDirs("src/main/kotlin", "../app/src/main/java")
        kotlin.include("io/github/huyatv/desktop/**", "io/github/huyatv/firetv/core/**", "io/github/huyatv/firetv/data/HuyaRepository.kt", "io/github/huyatv/firetv/data/HuyaHttp.kt", "io/github/huyatv/firetv/data/HuyaAccountClient.kt", "io/github/huyatv/firetv/data/HuyaDanmakuClient.kt", "io/github/huyatv/firetv/data/HuyaPlaybackTokenClient.kt", "io/github/huyatv/firetv/data/RoomPresentation.kt")
    }
    sourceSets.test {
        kotlin.srcDirs("src/test/kotlin", "../app/src/test/java")
        resources.srcDir("../app/src/test/resources")
        kotlin.include("io/github/huyatv/desktop/**", "io/github/huyatv/firetv/core/**", "io/github/huyatv/firetv/RoomPresentationTest.kt")
    }
}

dependencies {
    implementation("uk.co.caprica:vlcj:4.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.13.2")
    implementation("com.google.guava:guava:33.3.1-jre")
    testImplementation("junit:junit:4.13.2")
}
application {
    mainClass.set("io.github.huyatv.desktop.MainKt")
    applicationDefaultJvmArgs = listOf("-Dfile.encoding=UTF-8")
}
tasks.test { useJUnit(); systemProperty("java.awt.headless", "true") }
tasks.register<JavaExec>("networkProbe") {
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("io.github.huyatv.desktop.NetworkProbeKt")
    args(providers.gradleProperty("probeRoom").orElse("29385237").get())
    listOf("https.proxyHost", "https.proxyPort", "http.proxyHost", "http.proxyPort").forEach { key -> System.getProperty(key)?.let { systemProperty(key, it) } }
}
tasks.register<JavaExec>("renderPreview") {
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("io.github.huyatv.desktop.MainKt")
    args("--render", providers.gradleProperty("previewFile").orElse("build/preview.png").get())
    systemProperty("java.awt.headless", "true")
}

import java.util.Properties

plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
val releaseVersion=Properties().apply {rootProject.file("version.properties").inputStream().use {load(it)}}
android {
    namespace = "io.github.huyatv.firetv"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "io.github.huyatv.firetv"
        minSdk = 24
        targetSdk = 34
        versionCode = releaseVersion.getProperty("versionCode").toInt()
        versionName = releaseVersion.getProperty("versionName")
        testInstrumentationRunner = "android.test.InstrumentationTestRunner"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildTypes { release { isMinifyEnabled = false } }
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
        unitTests.all { test ->
            test.systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
            test.systemProperty("user.home", rootProject.layout.projectDirectory.dir(".gradle/test-home").asFile.absolutePath)
            test.doFirst { rootProject.layout.projectDirectory.dir(".gradle/test-home").asFile.mkdirs() }
            listOf("https.proxyHost","https.proxyPort","http.proxyHost","http.proxyPort").forEach { key ->
                System.getProperty(key)?.let { value -> test.systemProperty(key,value) }
            }
        }
    }
}
tasks.register<JavaExec>("networkProbe") {
    dependsOn("compileDebugUnitTestKotlin")
    classpath = tasks.named<Test>("testDebugUnitTest").get().classpath
    mainClass.set("io.github.huyatv.firetv.probe.NetworkProbe")
    workingDir(rootProject.projectDir)
    args(providers.gradleProperty("probeRooms").orElse("29385237").get().split(','))
    providers.gradleProperty("probeReport").orNull?.let { systemProperty("huyatv.probeReport",it) }
    listOf("https.proxyHost","https.proxyPort","http.proxyHost","http.proxyPort").forEach { key -> System.getProperty(key)?.let { value -> systemProperty(key,value) } }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    implementation("androidx.core:core:1.7.0")
    val media3 = "1.11.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("androidx.media3:media3-datasource-okhttp:$media3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.13.2")
    implementation("com.google.guava:guava:33.3.1-android")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16.1")
}

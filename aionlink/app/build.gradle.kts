// AionLink's own client (GPL-3.0-or-later), built as a library inside the single AionSonda app ("sonda" flavor of :app).
// The Android Auto receiver is the host app itself, so the surface bridge stays in one process.
plugins { id("com.android.library"); kotlin("android"); id("org.jetbrains.kotlin.plugin.compose") }
android {
    namespace = "org.aionlink.open"; compileSdk = 36
    defaultConfig {
        minSdk = 29
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures { compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_21; targetCompatibility = JavaVersion.VERSION_21 }
}
kotlin { jvmToolchain(21) }
dependencies {
    implementation(project(":core")); implementation(project(":protocol-api")); implementation(project(":protocol-iccoa"))
    implementation(project(":transport-bluetooth")); implementation(project(":vehicle-profiles"))
    implementation(project(":transport-usb"))
    implementation(project(":transport-wifi"))
    implementation(project(":projection"))
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")
}

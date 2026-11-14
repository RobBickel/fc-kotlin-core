plugins { alias(libs.plugins.android.library); alias(libs.plugins.kotlin.android) }
android {
    namespace = "com.firechannel.player"
    compileSdk = 35
    defaultConfig { minSdk = 28 } // Fire OS 7 (Android 9) and up
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    testOptions { unitTests.isReturnDefaultValues = true }
}
kotlin { jvmToolchain(17) }
dependencies {
    api(project(":core"))
    api(libs.media3.exoplayer)
    api(libs.media3.dash)
    api(libs.media3.hls)
    testImplementation(libs.kotlin.test)
}

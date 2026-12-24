plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.tony.freetv"
    compileSdk = 35
    defaultConfig { applicationId = "com.tony.freetv"; minSdk = 21; targetSdk = 35; versionCode = 1; versionName = "0.1" }
    val key = file("release.p12")
    if (key.exists()) signingConfigs.getByName("debug") {
        storeFile = key; storeType = "pkcs12"; keyAlias = "freetv"
        storePassword = System.getenv("KEY_PASSWORD"); keyPassword = System.getenv("KEY_PASSWORD")
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
}

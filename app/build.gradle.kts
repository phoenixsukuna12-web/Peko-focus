plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "app.peko.focus"
    compileSdk = 35
    defaultConfig { applicationId = "app.peko.focus"; minSdk = 29; targetSdk = 35; versionCode = 2; versionName = "1.0" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies { testImplementation("junit:junit:4.13.2") }

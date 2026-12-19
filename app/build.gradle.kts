plugins { id("com.android.application"); kotlin("android") }
android {
    namespace = "lab.mobile"
    compileSdk = 35
    defaultConfig { applicationId = "dev.labsync.inventory"; minSdk = 24; targetSdk = 34; versionCode = 1; versionName = "1.0" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(project(":core"))
    implementation("com.google.zxing:core:3.5.0")
}

plugins { id("com.android.application") version "9.1.1" }

android {
    namespace = "com.littyl.mictaker"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.littyl.mictaker"
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

import java.util.Properties
import java.io.FileInputStream

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// runway-signing — shared upload key from Watchtower secrets/
val rwKeystoreFile = file("/home/harsha/watchtower/secrets/keystore.properties")
val rwKeystore = Properties().apply { if (rwKeystoreFile.exists()) load(FileInputStream(rwKeystoreFile)) }

android {
    namespace = "com.littyl.listenfor"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.littyl.listenfor"
        minSdk = 26
        targetSdk = 37
        versionCode = (project.findProperty("RW_CODE") as String?)?.toInt() ?: 7  // runway-versioning
        versionName = (project.findProperty("RW_NAME") as String?) ?: "0.6.0"  // runway-versioning
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    sourceSets {
        getByName("test").kotlin.srcDir("src/sharedTest/java")
        getByName("androidTest").kotlin.srcDir("src/sharedTest/java")
        getByName("test").resources.srcDir("../model/fixtures/v5_2")
        getByName("androidTest").assets.srcDirs("../model/fixtures/v5_2", "../model/fixtures/v5_1")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }

    // runway-signing — wire the shared upload key into release builds. Absent on other
    // machines, where release falls back to the debug key.
    signingConfigs {
        if (rwKeystore.getProperty("storeFile") != null) {
            create("release") {
                storeFile = file(rwKeystore.getProperty("storeFile"))
                storePassword = rwKeystore.getProperty("storePassword")
                keyAlias = rwKeystore.getProperty("keyAlias")
                keyPassword = rwKeystore.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        // What Runway uploads to Google Play. No minify: the build Play gets is the build that was tested.
        release {
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        // Release code (not debuggable, no LeakCanary or StrictMode) signed with the debug key, for
        // soak and performance runs on emulators.
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
}

dependencies {
    implementation("com.google.ai.edge.litert:litert:1.4.2")
    debugImplementation("com.squareup.leakcanary:leakcanary-android:2.14")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test:runner:1.5.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.05.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    // The version ui-test pulls in calls an InputManager method that Android 17 no longer has.
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
}

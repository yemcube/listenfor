// A second app that takes the microphone, to reproduce "in use by another app" on an emulator.
// Build: ./gradlew -p tools/mictaker assembleDebug
pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }

dependencyResolutionManagement { repositories { google(); mavenCentral() } }

rootProject.name = "mictaker"

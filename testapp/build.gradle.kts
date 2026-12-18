// Tiny guest app used only by the CI emulator smoke test: it is added to a parallel space and launched there.
// Not shipped in Mi Parallel's APK.
plugins { id("com.android.application") }

android {
    namespace = "com.miladi.mptest.guest"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.miladi.mptest.guest"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }
    buildTypes { release { isMinifyEnabled = false } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    dynamicFeatures += setOf(":testsplit")
    lint { checkReleaseBuilds = false; abortOnError = false }
}

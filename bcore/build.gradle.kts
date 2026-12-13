// Parallel-space runtime ("virtual engine"). Adapted from NewBlackbox (github.com/ALEX5402/NewBlackbox, Apache-2.0),
// itself based on BlackBox by niunaijun (Apache-2.0). Native part: Dobby (Apache-2.0, prebuilt static), xDL (MIT).
plugins { id("com.android.library") }

android {
    namespace = "top.niunaijun.blackbox"
    compileSdk = 35
    // -Pmp.skipNative=true: compile-only check on hosts without an NDK (the APK would lack libblackbox.so).
    val skipNative = (project.findProperty("mp.skipNative") as String?) == "true"
    if (!skipNative) ndkVersion = "29.0.13846066"
    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
        // Release: ARM only. The CI emulator smoke test builds with -Pmp.abis=x86_64 (see .github/workflows/build.yml).
        ndk { abiFilters += ((project.findProperty("mp.abis") as String?) ?: "arm64-v8a,armeabi-v7a").split(",").map { it.trim() } }
    }
    buildFeatures { aidl = true }
    buildTypes { release { isMinifyEnabled = false } }
    if (!skipNative) externalNativeBuild { ndkBuild { path = file("src/main/cpp/Android.mk") } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint { checkReleaseBuilds = false; abortOnError = false }
    packaging { jniLibs { useLegacyPackaging = true } }
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.addAll(listOf("-Xlint:-deprecation", "-Xlint:-unchecked", "-Xlint:-rawtypes", "-nowarn"))
    options.encoding = "UTF-8"
}

dependencies {
    implementation(project(":black-reflection"))
    annotationProcessor(project(":black-compiler"))
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("com.google.android.material:material:1.12.0")
    implementation("com.moandjiezana.toml:toml4j:0.7.2")
    // LSPosed AndroidHiddenApiBypass (Apache-2.0): hidden-API exemption on Android 9-16 (replaces FreeReflection,
    // whose meta-reflection is denied on Android 14+ for targetSdk 35 apps).
    api("org.lsposed.hiddenapibypass:hiddenapibypass:6.2")
}

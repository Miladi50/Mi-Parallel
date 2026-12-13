// Parallel-space runtime ("virtual engine"). Adapted from NewBlackbox (github.com/ALEX5402/NewBlackbox, Apache-2.0),
// itself based on BlackBox by niunaijun (Apache-2.0). Native part: Dobby (Apache-2.0, prebuilt static), xDL (MIT).
plugins { id("com.android.library") }

android {
    namespace = "top.niunaijun.blackbox"
    compileSdk = 35
    ndkVersion = "29.0.13846066"
    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    buildFeatures { aidl = true }
    buildTypes { release { isMinifyEnabled = false } }
    externalNativeBuild { ndkBuild { path = file("src/main/cpp/Android.mk") } }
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
    // tiann/FreeReflection (MIT): hidden-API restriction bypass used by BlackBoxCore
    implementation("com.github.tiann:FreeReflection:3.2.2")
}

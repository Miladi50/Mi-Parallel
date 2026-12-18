// A real dex-carrying split of the CI guest app: used to prove the guest class loader gets base + splits.
plugins { id("com.android.dynamic-feature") }

android {
    namespace = "com.miladi.mptest.split"
    compileSdk = 35
    defaultConfig { minSdk = 24 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint { checkReleaseBuilds = false; abortOnError = false }
}

dependencies { implementation(project(":testapp")) }

plugins { id("com.android.application") }

android {
    namespace = "com.chaufon.mylongshot"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.chaufon.mylongshot"
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "0.1"
    }
}

// The app itself has no libraries beyond Kotlin's standard library. JUnit is only used by tests.
dependencies { testImplementation("junit:junit:4.13.2") }

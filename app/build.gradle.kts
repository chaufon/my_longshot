plugins { id("com.android.application") }

android {
    namespace = "com.chaufon.mylongshot"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.chaufon.mylongshot"
        minSdk = 29
        targetSdk = 37
        // Releases take the version from the git tag; other builds use these.
        versionCode = providers.gradleProperty("mylongshot.versionCode").orNull?.toInt() ?: 2
        versionName = providers.gradleProperty("mylongshot.versionName").orNull ?: "0.2"
    }

    val keystore = providers.gradleProperty("mylongshot.keystore").orNull
    signingConfigs {
        if (keystore != null) {
            create("release") {
                storeFile = file(keystore)
                storePassword = providers.gradleProperty("mylongshot.keystorePassword").get()
                keyAlias = providers.gradleProperty("mylongshot.keyAlias").get()
                keyPassword = storePassword
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            // Without a release key, release builds use the debug key.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    testOptions { unitTests.all { it.maxParallelForks = 2 } }
}

androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        val apks = variant.artifacts.get(com.android.build.api.artifact.SingleArtifact.APK)
        tasks.register<Copy>("apk") {
            description = "Builds the release app and writes build/my-longshot.apk."
            from(apks) {
                include("*.apk")
                rename { "my-longshot.apk" }
            }
            into(rootProject.layout.buildDirectory)
        }
    }
}

// The app itself has no libraries beyond Kotlin's standard library. JUnit is only used by tests.
dependencies { testImplementation("junit:junit:4.13.2") }

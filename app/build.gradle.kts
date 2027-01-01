plugins { id("com.android.application") version "9.3.1" }

val releaseKeystore = providers.environmentVariable("GYM_KEYSTORE").orNull
fun repo(name: String, fallback: String) = providers.gradleProperty(name).orElse(fallback).get().also {
    require(it.isEmpty() || it.matches(Regex("[A-Za-z0-9-]+/[A-Za-z0-9_.-]+"))) { "Expected owner/repo for $name" }
}
android {
    namespace = "com.shubhpandiya.gymtrainer"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.shubhpandiya.gymtrainer"
        minSdk = 36
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = providers.gradleProperty("gymVersionCode").orElse("4").get().toInt().also { require(it in 1..2_100_000_000) }
        versionName = providers.gradleProperty("gymVersionName").orElse("1.1.1").get().also {
            require(it.matches(Regex("""(?:0|[1-9][0-9]{0,5})\.(?:0|[1-9][0-9]{0,5})\.(?:0|[1-9][0-9]{0,5})""")))
        }
        buildConfigField("String", "UPDATE_REPO", "\"${repo("gymUpdateRepo", "")}\"")
        buildConfigField("String", "PRIVATE_REPO", "\"${repo("gymPrivateRepo", "Shubh-Pandiya/gym-trainer")}\"")
    }
    buildFeatures { buildConfig = true }
    signingConfigs {
        if (releaseKeystore != null) create("gym") {
            storeFile = file(releaseKeystore)
            storePassword = providers.environmentVariable("GYM_STORE_PASSWORD").get()
            keyAlias = providers.environmentVariable("GYM_KEY_ALIAS").get()
            keyPassword = providers.environmentVariable("GYM_KEY_PASSWORD").get()
        }
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".preview"
            buildConfigField("String", "UPDATE_REPO", "\"\"")
        }
        release { if (releaseKeystore != null) signingConfig = signingConfigs.getByName("gym") }
    }
}
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test:runner:1.5.2")
}

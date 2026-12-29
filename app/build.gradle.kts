plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

android {
    namespace = "app.pulse.homelab"
    compileSdk = 37

    defaultConfig {
        // The sideloaded phone keeps its old id: build for it with -Ppulse.appId=app.pulse.homelab.
        applicationId = providers.gradleProperty("pulse.appId").getOrElse("com.krabisko.homelabpulse")
        minSdk = 31
        targetSdk = 37
        versionCode = 13
        versionName = "1.2.0"
        // Phone backup add-on: only in builds made with -Ppulse.phoneBackup=true (it needs the private desktop app).
        resValue("bool", "phone_backup", providers.gradleProperty("pulse.phoneBackup").orNull.toBoolean().toString())
    }

    // Play upload key: set PULSE_KEYSTORE, PULSE_KEYSTORE_PASSWORD, PULSE_KEY_ALIAS, PULSE_KEY_PASSWORD. Without them the release is debug-signed (sideload).
    val uploadKeystore = System.getenv("PULSE_KEYSTORE")
    if (uploadKeystore != null) signingConfigs.create("upload") {
        storeFile = file(uploadKeystore)
        storePassword = System.getenv("PULSE_KEYSTORE_PASSWORD")
        keyAlias = System.getenv("PULSE_KEY_ALIAS")
        keyPassword = System.getenv("PULSE_KEY_PASSWORD")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (uploadKeystore != null) "upload" else "debug")
        }
    }
    sourceSets.getByName("main").assets.srcDir("../docs/legal")
    buildFeatures { compose = true; resValues = true }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.datastore.preferences)
    implementation(libs.glance.appwidget)
    implementation(libs.glance.material3)
    implementation(libs.work.runtime)
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)
    implementation(libs.jsch)
    implementation(libs.bcprov)
    implementation(libs.okhttp)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.okhttp.tls)
    testImplementation(libs.coroutines.test)
}

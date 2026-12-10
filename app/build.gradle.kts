plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ksp)
    alias(libs.plugins.roborazzi)
}

// Number of commits on main, computed by the CI workflow.
val appVersionCode = providers.environmentVariable("VERSION_CODE").orNull?.toInt() ?: 1

// Path of the release keystore. When it is absent, release builds are signed
// with the debug key (used for emulator tests).
val releaseStoreFile = providers.environmentVariable("SIGNING_STORE_FILE").orNull

// Room writes the exported database schema here; it is committed to the repository.
val roomSchemaDir = "$projectDir/schemas"

android {
    namespace = "app.timebox"
    // Compose 1.13 libraries declare a minimum compile SDK of 37.1.
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "app.timebox"
        minSdk = 33
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionCode.toString()
    }

    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = file(releaseStoreFile)
                storePassword = System.getenv("SIGNING_PASSWORD")
                keyAlias = "timebox"
                keyPassword = System.getenv("SIGNING_PASSWORD")
                storeType = "pkcs12"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (releaseStoreFile != null) "release" else "debug")
        }
    }

    sourceSets {
        // Robolectric tests read assets from the debug variant; the migration
        // tests need the exported schemas there. Release builds do not include them.
        getByName("debug") {
            assets.srcDir(roomSchemaDir)
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

ksp {
    arg("room.schemaLocation", roomSchemaDir)
    arg("room.generateKotlin", "true")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.reorderable)
    implementation(libs.colorpicker.compose)
    implementation(libs.material.kolor)
    implementation(libs.commons.csv)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.kotest.property)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

tasks.withType<Test>().configureEach {
    // The example tables are written for this time zone.
    systemProperty("user.timezone", "Asia/Taipei")
    testLogging {
        events("passed", "skipped", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

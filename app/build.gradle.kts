import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// The app's own FinTS registration number. It must not appear in published source code, so
// it lives in the keystore folder, which git ignores. Without the file the app says that it can't connect yet.
val fintsNumber = Properties().apply {
    val file = rootProject.file("keystore/fints.properties")
    if (file.exists()) file.inputStream().use(::load)
}.getProperty("number").orEmpty().trim()

val signing = Properties().apply {
    val file = rootProject.file("keystore/keystore.properties")
    if (file.exists()) file.inputStream().use(::load)
}

android {
    namespace = "de.laicai.app"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "de.laicai.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 19
        versionName = "0.15.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // All install over each other and keep your data.
    //  offline: has no internet permission at all, so nothing can leave the phone.
    //  online:  reads Sparkassen over FinTS, and DKB and PayPal through Enable Banking, with the internet permission.
    //  dkb:     reads DKB straight from the bank over FinTS, with the internet permission.
    flavorDimensions += "connection"
    productFlavors {
        create("offline") { dimension = "connection" }
        create("online") {
            dimension = "connection"
            versionNameSuffix = "-online"
            buildConfigField("String", "FINTS_NUMBER", "\"$fintsNumber\"")
        }
        create("dkb") {
            dimension = "connection"
            versionNameSuffix = "-dkb"
            buildConfigField("String", "FINTS_NUMBER", "\"$fintsNumber\"")
        }
    }

    signingConfigs {
        if (signing.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(signing.getProperty("storeFile"))
                storePassword = signing.getProperty("storePassword")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // Leaves out unused code and pictures. What is looked up by name is kept in proguard-rules.pro.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    // The made-up bank files are shared by the tests on the computer and on a phone.
    sourceSets.getByName("test").resources.directories.add("src/androidTest/assets")

    for (flavor in listOf("Online", "Dkb")) {
        sourceSets.getByName(flavor.lowercase()).kotlin.directories.add("src/fints/kotlin")
        sourceSets.getByName("androidTest$flavor").kotlin.directories.add("src/androidTestFints/kotlin")
    }

    packaging {
        resources.excludes += setOf("META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/DEPENDENCIES", "META-INF/maven/**")
    }

    // Google's list of libraries, encrypted into the app. Not needed outside the Play Store.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":connect"))
    "onlineImplementation"(project(":fints"))
    "dkbImplementation"(project(":fints"))
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.biometric:biometric:1.1.0")
    // biometric pulls in a version from 2020 that crashes when a file picker opens.
    implementation("androidx.fragment:fragment:1.8.9")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    testImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("androidx.test.espresso:espresso-core:3.7.0")
    testImplementation("org.robolectric:robolectric:4.16")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
}

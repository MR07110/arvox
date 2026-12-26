plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val code = providers.gradleProperty("arvoxVersionCode").orElse("1").get().toInt()
// Doimiy imzo faqat CI secret'dan keladi. U bo'lmasa debug imzo ishlatiladi va release chiqarilmaydi.
val keyFile: String? = providers.environmentVariable("ARVOX_KEY_FILE").orNull?.takeIf { it.isNotBlank() }

android {
    namespace = "uz.qos1mov.arvox"
    compileSdk = 36

    defaultConfig {
        applicationId = "uz.qos1mov.arvox"
        minSdk = 24
        targetSdk = 36
        versionCode = code
        versionName = "1.0.$code"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (keyFile != null) {
            create("arvox") {
                storeFile = file(keyFile)
                storePassword = providers.environmentVariable("ARVOX_KEY_PASSWORD").get()
                keyAlias = "arvox"
                keyPassword = providers.environmentVariable("ARVOX_KEY_PASSWORD").get()
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (keyFile != null) "arvox" else "debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    lint {
        abortOnError = true
        checkReleaseBuilds = false
        disable += setOf("GradleDependency", "AndroidGradlePluginVersion", "OldTargetApi")
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}

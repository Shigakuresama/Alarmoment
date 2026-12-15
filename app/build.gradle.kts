plugins {
    id("com.android.application") version "8.13.2"
    id("org.jetbrains.kotlin.android") version "2.3.10"
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.10"
    id("com.google.devtools.ksp") version "2.3.6"
}

// Public builds use only the debug signer. The release bundle is unsigned.
android {
    namespace = "app.bridgealarm"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.bridgealarm"
        minSdk = 28
        targetSdk = 36
        versionCode = 8
        versionName = "0.4.4"
        buildConfigField("String", "PLAY_KEY", "\"\"")
        buildConfigField("boolean", "CHECKOUT", "false")
        buildConfigField("boolean", "PRO_PREVIEW", "false")
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        create("beta") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            versionNameSuffix = "-beta8"
            buildConfigField("boolean", "PRO_PREVIEW", "true")
        }
        debug {
            applicationIdSuffix = ".dev"
            buildConfigField("boolean", "PRO_PREVIEW", "true")
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

// Room exports one shared schema per version. Don't let two variants create that file
// concurrently when running the full release gate immediately after adding a migration.
tasks.matching { it.name == "kspBetaKotlin" }.configureEach { mustRunAfter("kspDebugKotlin") }
tasks.matching { it.name == "kspReleaseKotlin" }.configureEach {
    mustRunAfter("kspDebugKotlin", "kspBetaKotlin")
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.activity:activity-compose:1.12.2")
    implementation("androidx.fragment:fragment:1.8.9")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.room:room-runtime:2.8.4")
    implementation("androidx.work:work-runtime:2.10.5")
    ksp("androidx.room:room-compiler:2.8.4")
    implementation("com.android.billingclient:billing:9.2.1")
    implementation("com.google.android.gms:play-services-ads:25.5.0")
    implementation("com.google.android.ump:user-messaging-platform:4.0.0")
    testImplementation("junit:junit:4.13.2")
}

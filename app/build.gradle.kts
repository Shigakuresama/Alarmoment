plugins {
    id("com.android.application") version "8.13.2"
    id("org.jetbrains.kotlin.android") version "2.3.10"
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.10"
    id("com.google.devtools.ksp") version "2.3.6"
}

// Only release uses the Play Console ID. The two test variants preserve their Beta 10 identities.
// A production origin is pinned at build time. No token or client secret belongs in the APK.
val sharingOrigin = providers.gradleProperty("alarmomentOrigin")
    .orElse(providers.environmentVariable("ALARMOMENT_ORIGIN")).orElse("").get().trimEnd('/')
require(!sharingOrigin.endsWith(".local") && !sharingOrigin.endsWith(".localhost") && (sharingOrigin.isEmpty() || sharingOrigin.matches(Regex("https://([a-z0-9-]+[.])+[a-z]{2,63}")))) {
    "Use a public HTTPS origin with no path."
}

val supportEmail = providers.gradleProperty("alarmomentSupport")
    .orElse(providers.environmentVariable("ALARMOMENT_SUPPORT")).orElse("").get().trim()
require(supportEmail.isEmpty() || supportEmail.matches(Regex("[a-zA-Z0-9._+-]+@[a-zA-Z0-9.-]+[.][a-zA-Z]{2,63}"))) {
    "Specify a public support email address."
}

android {
    namespace = "app.bridgealarm"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.alarmoment.myapp"
        buildConfigField("String", "SUPPORT_EMAIL", "\"" + supportEmail + "\"")
        buildConfigField("String", "SHARING_ORIGIN", "\"" + sharingOrigin + "\"")
        // Opt-in: lets a ringing alarm open its own screen while the phone is unlocked.
        buildConfigField("boolean", "ALARM_OVER_APPS", "true")
        // Disabled in Google Play release bundles; enabled in debug and standalone demo APKs.
        buildConfigField("boolean", "STRICT_DEVICE_GUARD", "false")
        minSdk = 28
        targetSdk = 36
        versionCode = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionName = "0.5.15"
        buildConfigField("String", "PLAY_KEY", "\"\"")
        buildConfigField("boolean", "CHECKOUT", "false")
        buildConfigField("boolean", "PRO_PREVIEW", "false")
    }
    // The in-app switch and direct-boot alarms must work in both languages offline.
    bundle { language { enableSplit = false } }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        // Test optional unlocked-screen alarm access separately from the Play permission list.
        // The side-by-side preview never shares the Play signing identity or beta data.
        create("demo") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            applicationIdSuffix = ".preview"
            versionNameSuffix = "-preview"
            signingConfig = signingConfigs.getByName("debug")
            buildConfigField("boolean", "STRICT_DEVICE_GUARD", "true")
        }
        create("beta") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            versionNameSuffix = "-beta10"
            buildConfigField("boolean", "PRO_PREVIEW", "true")
        }
        debug {
            versionNameSuffix = "-beta10"
            buildConfigField("boolean", "PRO_PREVIEW", "true")
            buildConfigField("boolean", "STRICT_DEVICE_GUARD", "true")
        }
    }
    for (variant in listOf("debug", "beta")) {
        sourceSets[variant].java.srcDir("src/preview/java")
    }
    sourceSets["demo"].java.srcDir("src/release/java")
    sourceSets["main"].assets.srcDir("../server/legal")
    sourceSets["test"].resources.srcDir("../contracts/fixtures")
    sourceSets["androidTest"].assets.srcDir("schemas")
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
tasks.matching { it.name == "kspDemoKotlin" }.configureEach {
    mustRunAfter("kspDebugKotlin", "kspBetaKotlin")
}
tasks.matching { it.name == "kspReleaseKotlin" }.configureEach {
    mustRunAfter("kspDebugKotlin", "kspBetaKotlin", "kspDemoKotlin")
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.12.01"))
    implementation("androidx.compose.material3:material3")
    val camera = "1.5.3"
    implementation("androidx.camera:camera-camera2:$camera")
    implementation("androidx.camera:camera-view:$camera")
    implementation("androidx.camera:camera-lifecycle:$camera")
    implementation("com.google.zxing:core:3.5.4")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.activity:activity-compose:1.12.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.room:room-runtime:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    for (variant in listOf("debug", "beta")) {
        add("${variant}Implementation", "com.android.billingclient:billing:9.2.1")
    }
    implementation("androidx.credentials:credentials:1.6.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.6.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.2.1")
    // Only messages that say "something changed". There is no Firebase Analytics.
    implementation("com.google.firebase:firebase-messaging:26.0.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.12.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

// The standalone demo can ship more than once while a Play build is under review.
// Keep its installation sequence independent of the Play version code.
androidComponents.onVariants(androidComponents.selector().withBuildType("demo")) { variant ->
    val demoRevision = 1
    require(demoRevision in 1..99)
    variant.outputs.forEach { output ->
        output.versionCode.set(output.versionCode.get() * 100 + demoRevision)
    }
}

// A preview without the sharing origin ships with Groups switched off. The release recipe
// passes -PpreviewRelease so a published preview can't be built without it; CI's demo build
// (scripts/ci.sh --bundle) stays origin-free.
val demoHasOrigin = sharingOrigin.isNotEmpty()
val previewRelease = providers.gradleProperty("previewRelease").isPresent
tasks.matching { it.name == "preDemoBuild" }.configureEach {
    doFirst {
        check(!previewRelease || demoHasOrigin) {
            "Set ALARMOMENT_ORIGIN (or -PalarmomentOrigin) for the preview release, or Groups is disabled."
        }
    }
}

androidComponents.onVariants(androidComponents.selector().withBuildType("beta")) {
    it.applicationId.set("app.bridgealarm")
}
androidComponents.onVariants(androidComponents.selector().withBuildType("debug")) {
    it.applicationId.set("app.bridgealarm.dev")
}

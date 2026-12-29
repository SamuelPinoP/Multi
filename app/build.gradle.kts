import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    id("org.jetbrains.kotlin.kapt")
    alias(libs.plugins.google.services)
}

/**
 * Stops the build at an address that the app couldn't sign in to: AuthServer takes only the address that AI Multi gives
 * itself, the issuer in its /.well-known/oauth-authorization-server, which is https with nothing after the host.
 */
fun requireIssuer(name: String, url: String) = require(Regex("https://[a-z0-9.-]+(:[0-9]+)?").matches(url)) {
    "$name must be an https address with nothing after the host, as AI Multi's issuer is. It is \"$url\"."
}

android {
    namespace = "com.example.multi"
    compileSdk = 35

    defaultConfig {
        // The app's ID on Google Play, the owner's decision (#745). A published ID never changes: another one is another
        // app, which doesn't update this one. Debug builds keep the old ID for now (androidComponents, below). The Kotlin
        // package stays com.example.multi (namespace).
        applicationId = "io.github.samuelpinop.aimulti"
        minSdk = 26
        targetSdk = 35
        // CI's publish job gives each merge to master a higher version, so the phone installs it over the last one
        // (CONTRIBUTING.md, "The owner's phone"). Builds on a PC stay 1 and "1.0".
        versionCode = providers.gradleProperty("multiVersionCode").orNull?.toInt() ?: 1
        versionName = providers.gradleProperty("multiVersionName").orNull ?: "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        // CI's publish job signs with the owner's debug keystore, so the phone installs each merge over its Multi
        // (#822). It names the file, because the Android build looks for debug.keystore in ANDROID_USER_HOME when
        // that's set, not in ~/.android. The password and key name stay Android's debug defaults.
        getByName("debug") {
            providers.gradleProperty("multiDebugKeystore").orNull?.let { storeFile = file(it) }
        }
    }

    buildTypes {
        debug {
            // A local AI Multi: 10.0.2.2 is the PC, seen from the Android emulator (#740). The side-by-side check
            // gives another port when something else is at 3000 (#896), and CI's publish job gives the build for the
            // owner's phone the real one (#854, CONTRIBUTING.md, "The owner's phone"). Debug builds use http only with
            // the local one (network_security_config.xml).
            val aiMultiUrl = providers.gradleProperty("multiAiMultiUrl").orNull
                ?.also { if (!Regex("http://10\\.0\\.2\\.2:[0-9]+").matches(it)) requireIssuer("multiAiMultiUrl", it) }
                ?: "http://10.0.2.2:3000"
            buildConfigField("String", "AI_MULTI_URL", "\"$aiMultiUrl\"")
        }
        release {
            // The real AI Multi (#846), as the build for the owner's phone.
            val aiMultiUrl = "https://ai-multi-task-management-vercel.vercel.app"
            requireIssuer("The release builds' AI_MULTI_URL", aiMultiUrl)
            buildConfigField("String", "AI_MULTI_URL", "\"$aiMultiUrl\"")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
        isCoreLibraryDesugaringEnabled = true
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    lint {
        // Pre-existing lint debt (deprecated APIs, missing content descriptions,
        // etc.) is captured in lint-baseline.xml so CI gates *new* regressions
        // without blocking on a big-bang cleanup. Newly introduced issues fail
        // the build; anything in the baseline is reported as informational.
        baseline = file("lint-baseline.xml")
        warningsAsErrors = false
        abortOnError = true
    }
    sourceSets {
        // Room's MigrationTestHelper reads the exported schemas (see kapt below)
        // as assets, so migration tests run against the exact schema of every
        // version the app has had. Robolectric only sees the debug variant's
        // merged assets (not src/test), so the schemas ride along in debug
        // builds, a few KB each; release builds don't include them.
        getByName("debug").assets.srcDir("$projectDir/schemas")
        // AI Multi's stand-in, with sync, and the fakes that both the unit tests and the emulator tests use.
        listOf("test", "androidTest").forEach { getByName(it).java.srcDir("src/sharedTest/java") }
    }
    testOptions {
        // Robolectric needs the merged resources and assets, including the
        // schemas above, to run Room migration tests on the JVM.
        unitTests.isIncludeAndroidResources = true
    }
}

// Debug builds keep the ID from before #745, com.example.multi, until the app is on Google Play. The owner's phone runs
// them (CONTRIBUTING.md, "The owner's phone"), and to Android a new ID is another app: the phone would get an empty
// AI Multi beside the old one, and the goals, reminders and recordings in it would stay behind. Release builds have the
// app's own ID, so the two install side by side. Later, debug builds take io.github.samuelpinop.aimulti.debug.
androidComponents {
    onVariants(selector().withBuildType("debug")) { variant ->
        variant.applicationId.set("com.example.multi")
    }
}

// DesignTokensTest checks the theme's colors against DESIGN.md, and AiMultiAddressTest the release builds' address
// against CI's, so a change to one of these files reruns the unit tests instead of leaving them up to date.
tasks.withType<Test>().configureEach {
    inputs.files(rootProject.files("DESIGN.md", "app/build.gradle.kts", ".github/workflows/ci.yml"))
        .withPropertyName("filesThatTestsRead")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

// The Android that Robolectric runs the unit tests on. Robolectric would download it from Maven Central by itself, in
// every CI run and without a second try. Gradle gets it like any other library, so CI's cache keeps it.
val robolectricAndroid: Configuration by configurations.creating

class RobolectricAndroid(@get:Classpath val jar: FileCollection) : CommandLineArgumentProvider {
    override fun asArguments() = listOf("-Drobolectric.dependency.dir=${jar.singleFile.parent}")
}

tasks.withType<Test>().configureEach {
    jvmArgumentProviders.add(RobolectricAndroid(robolectricAndroid))
}

// Firebase's settings, google-services.json, aren't in the repository (CONTRIBUTING.md, "Push messages"). Without them
// the app builds and works just the same, only without push messages. A file without this build's ID stops the build:
// "No matching client found for package name".
googleServices {
    missingGoogleServicesStrategy = MissingGoogleServicesStrategy.IGNORE
}

kapt {
    arguments {
        // Room writes each database version's schema to app/schemas/. The files
        // are committed: they are what the migration tests check against.
        arg("room.schemaLocation", "$projectDir/schemas")
    }
}

// navigation-compose brings lifecycle-viewmodel-compose, and Gradle would take lifecycle's 2.9, which upgrades
// Compose to 1.7.8. This version works with the Compose version that composeBom sets.
// composeBom would also set Material3 to 1.3.0, which looks different: libs.versions.toml keeps 1.2.1, for both of its
// libraries (#819).
configurations.configureEach {
    resolutionStrategy.force(libs.androidx.lifecycle.viewmodel.compose)
    resolutionStrategy.force(libs.androidx.material3)
    resolutionStrategy.force("androidx.compose.material3:material3-android:${libs.versions.material3.get()}")
}

dependencies {
    implementation("org.burnoutcrew.composereorderable:reorderable:0.9.6")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    kapt(libs.androidx.room.compiler)
    implementation(libs.appauth)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)
    implementation(libs.firebase.messaging)
    implementation(libs.apache.poi)
    implementation(libs.kizitonwose.calendar.compose)
    implementation("nl.dionsegijn:konfetti-compose:2.0.2")
    testImplementation(libs.junit)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation("androidx.test:core:1.5.0")
    testImplementation("androidx.room:room-testing:2.6.1")
    testImplementation("org.robolectric:robolectric:4.13")
    robolectricAndroid(libs.robolectric.android)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
    coreLibraryDesugaring(libs.desugar.jdk.lib)
}

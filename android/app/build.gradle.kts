import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ktlint)
}

// Release signing is opt-in: drop an untracked android/keystore.properties next to this
// module's parent with storeFile/storePassword/keyAlias/keyPassword and the release build
// is signed. Without it the build still succeeds, it just produces an unsigned APK, so CI
// and fresh clones never need the secret.
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystorePropertiesFile.inputStream().use { keystoreProperties.load(it) }
}
val configuredStoreFile = keystoreProperties.getProperty("storeFile").orEmpty()
val releaseStoreFile =
    if (configuredStoreFile.isBlank()) {
        null
    } else {
        rootProject.file(configuredStoreFile).takeIf { it.exists() }
    }

// Version lives in gradle.properties so a release bump is a one-line edit that does not
// touch the build script (and CI can override it with -PtubelimiterVersionCode=...).
val appVersionCode = (project.property("tubelimiterVersionCode") as String).trim().toInt()
val appVersionName = (project.property("tubelimiterVersionName") as String).trim()

android {
    namespace = "com.tubelimiter.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.tubelimiter.app"
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName

        // Names the runner class that executes src/androidTest on a device or emulator.
        // It lives in androidx.test:runner, which androidx.test.ext:junit does not pull in,
        // hence the separate dependency below.
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (releaseStoreFile != null) {
                signingConfig = signingConfigs.getByName("release")
            }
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

    // 앱 안에서 언어를 바꿀 수 있으므로(locale/AppLocales.kt) 모든 언어 리소스가 기기에 깔려 있어야
    // 한다. 기본값대로 언어별로 쪼개면 Play는 기기 언어 것만 내려줘서, 한국어 폰에서 English를
    // 골라도 영어 문구가 없어 한국어로 떨어진다.
    bundle {
        language {
            enableSplit = false
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.datastore.preferences)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(platform(libs.supabase.bom))
    implementation(libs.supabase.auth)
    implementation(libs.supabase.postgrest)
    implementation(libs.supabase.functions)
    implementation(libs.ktor.client.okhttp)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    // 화면 스크린샷 테스트(ui/ScreenshotTest.kt) — UI를 바꾸면 이걸로 실제 화면을 보고 끝낸다.
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    // Instrumentation tests (src/androidTest): they need a real Android runtime, so they run
    // via `connectedDebugAndroidTest` on a device/emulator, not with the JVM unit tests.
    // No Espresso/Compose test rule here on purpose - the one suite that exists exercises the
    // DataStore layer, not the UI; see SettingsStoreRoundTripTest's header for why.
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}

ktlint {
    // The existing source is formatted in IntelliJ's Kotlin style, not ktlint's stricter
    // "ktlint_official" one; pinning the style keeps the check meaningful (unused imports,
    // import order, indentation, spacing) instead of demanding a wholesale reformat.
    // @Composable functions are PascalCase by convention, not a naming violation.
    additionalEditorconfig.set(
        mapOf(
            "ktlint_code_style" to "intellij_idea",
            "ktlint_function_naming_ignore_when_annotated_with" to "Composable,Preview",
            // Pure line-wrapping preference; the source deliberately wraps expression
            // bodies that ktlint would pull back onto the signature line.
            "ktlint_standard_function-signature" to "disabled",
        ),
    )
    // The backlog is cleared, so the check is enforcing: a violation fails the build.
    // `./gradlew ktlintFormat` fixes the auto-correctable ones.
    ignoreFailures.set(false)
}

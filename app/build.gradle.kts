plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.cliui"
    compileSdk = 35

    defaultConfig {
        // Change to a reverse domain you own before the first release; it can never change afterwards.
        applicationId = "dev.cliui"
        minSdk = 29          // Android 10: roles (Home/SMS/Dialer), BiometricPrompt, scoped storage
        targetSdk = 35
        versionCode = 28
        versionName = "0.22.3"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures { buildConfig = true; aidl = true; viewBinding = true }

    /*
     * Two store builds from one code base.
     *   fdroid — everything: full Debian layer downloaded from deb.debian.org (apt), installs from F-Droid repos,
     *            optional accessibility helper. Reproducible, no proprietary libraries.
     *   play   — Google Play policy: no executable code downloaded at runtime, so the Linux layer ships only the
     *            tools packed inside the APK (BusyBox + bundled binaries), no REQUEST_INSTALL_PACKAGES (pkg opens
     *            store pages instead), no accessibility service.
     */
    flavorDimensions += "store"
    productFlavors {
        create("fdroid") {
            dimension = "store"
            buildConfigField("boolean", "LINUX_DOWNLOADS", "true")
            buildConfigField("boolean", "APK_INSTALLS", "true")
            buildConfigField("boolean", "ACCESSIBILITY", "true")
            buildConfigField("String", "STORE", "\"fdroid\"")
        }
        create("play") {
            dimension = "store"
            versionNameSuffix = "-play"
            buildConfigField("boolean", "LINUX_DOWNLOADS", "false")
            buildConfigField("boolean", "APK_INSTALLS", "false")
            buildConfigField("boolean", "ACCESSIBILITY", "false")
            buildConfigField("String", "STORE", "\"play\"")
        }
    }

    /*
     * Signing: CI passes the key through environment variables (from the repository secrets KEYSTORE_BASE64 and
     * KEYSTORE_PASSWORD). With a key, debug and release builds share one signature, so every new build installs as
     * an update over the last one. Without a key, builds use a throw-away debug key. F-Droid signs with its own key.
     */
    val releaseKey = System.getenv("CLIUI_KEYSTORE")?.let { file(it) }?.takeIf { it.exists() }
    signingConfigs {
        if (releaseKey != null) create("release") {
            storeFile = releaseKey
            storePassword = System.getenv("CLIUI_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("CLIUI_KEY_ALIAS") ?: "cliui"
            keyPassword = System.getenv("CLIUI_KEY_PASSWORD") ?: System.getenv("CLIUI_KEYSTORE_PASSWORD")
        }
    }

    buildTypes {
        debug {
            if (releaseKey != null) signingConfig = signingConfigs.getByName("release")
        }
        release {
            // Code shrinking stays off until release builds have been tested on devices (reflection in mail, Shizuku).
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (releaseKey != null) "release" else "debug")
        }
    }

    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }

    // F-Droid reproducible builds: no dependency-info blob signed by Google.
    dependenciesInfo { includeInApk = false; includeInBundle = false }

    packaging {
        jniLibs.useLegacyPackaging = true   // native tools (proot, busybox) must be real files in nativeLibraryDir to be executed (W^X)
        resources.excludes += setOf("META-INF/LICENSE.md", "META-INF/NOTICE.md", "META-INF/*.kotlin_module")
    }
}

dependencies {
    implementation(project(":core"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-service:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // Elevated helper (shell uid via Wireless debugging, no root). Apache-2.0.
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    // IMAP/SMTP for Gmail and other mail servers. EPL-2.0 / GPL-2.0-with-classpath-exception.
    implementation("com.sun.mail:android-mail:1.6.7")
    implementation("com.sun.mail:android-activation:1.6.7")
    // Debian rootfs (tar.xz) extraction. Apache-2.0 / public domain.
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("org.tukaani:xz:1.10")
    testImplementation(kotlin("test"))
}

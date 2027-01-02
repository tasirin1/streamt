plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("io.gitlab.arturbosch.detekt")
    id("org.jlleitschuh.gradle.ktlint")
    id("org.jetbrains.kotlinx.kover")
}

// Tools audit Kotlin: temuan lama di baseline, temuan baru
// menggagalkan CI (job audit di build.yml).
detekt {
    buildUponDefaultConfig = true
    allRules = false
    parallel = true
    config.setFrom(files("$rootDir/config/detekt/detekt.yml"))
    baseline = file("$rootDir/config/detekt/baseline.xml")
}

ktlint {
    version.set("1.3.1")
    android.set(true)
    baseline.set(file("$rootDir/config/ktlint/baseline.xml"))
}

// Gerbang coverage: logika murni teruji, UI Android tidak;
// batas total konservatif supaya penurunan besar tertangkap.
kover {
    reports {
        verify {
            rule {
                minBound(9)
            }
        }
    }
}
android {
    namespace = "id.tasirin.streaming"
    compileSdk = 34
    defaultConfig {
        applicationId = "id.tasirin.streaming"
        // Android 6 (STB B860H) ke atas, HP dan Android TV satu APK.
        minSdk = 23
        targetSdk = 34
        versionCode = 71
        versionName = "0.1.71"
    }
    signingConfigs {
        // Sideload pemilik: keystore permanen dari GitHub
        // Actions Secrets (RELEASE_KEYSTORE_*), diteruskan
        // workflow lewat env. Cache CI terbukti tidak
        // persisten (sertifikat berubah tiap rilis), jadi
        // tidak dipakai lagi. Tanpa env (PR/lokal) jatuh ke
        // kunci debug sekali pakai. Jangan commit keystore.
        create("sideload") {
            val ksPath = System.getenv("RELEASE_KEYSTORE_PATH")
            if (!ksPath.isNullOrBlank()) {
                storeFile = file(ksPath)
                storeType = "PKCS12"
                storePassword = System.getenv("RELEASE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
            } else {
                storeFile = file(System.getProperty("user.home") + "/.android/debug.keystore")
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }
    buildTypes {
        release {
            isDebuggable = false
            signingConfig = signingConfigs.getByName("sideload")
            // Closed-source: R8 minify+obfuscate+shrink
            // supaya APK dibongkar tidak terbaca polos.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Hash commit tidak ikut tertanam di APK rilis.
            vcsInfo {
                include = false
            }
        }
    }
    // Bytecode 1.8: target 17 belum terbukti di ART Android 6
    // STB B860H; D8 tetap mengolah dependensi, JDK CI tetap 17.
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    kotlinOptions { jvmTarget = "1.8" }
    lint {
        baseline = file("lint-baseline.xml")
        abortOnError = true
        checkDependencies = true
    }
}
dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.media3:media3-exoplayer:1.3.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.3.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.3.1")
    implementation("androidx.media3:media3-ui:1.3.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.3.1")
    implementation("com.github.bumptech.glide:glide:4.16.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.1")
    testImplementation("junit:junit:4.13.2")
    // OSV-Scanner: guava transitif 32.1.3-android kena
    // GHSA-xxph-c9ww-hj94 (High), paksa versi perbaikan.
    constraints {
        implementation("com.google.guava:guava:33.8.0-android")
    }
}

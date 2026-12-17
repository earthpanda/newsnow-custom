import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val localSigningFile = providers.environmentVariable("NEWSNOW_SIGNING_PROPERTIES").orNull?.let(::file)
val localSigning = localSigningFile?.let { source -> Properties().apply { source.inputStream().use(::load) } }

android {
    namespace = "com.earthpanda.newsnow"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.earthpanda.newsnow"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    signingConfigs {
        if (localSigningFile != null && localSigning != null) {
            create("local") {
                storeFile = localSigningFile.parentFile.resolve(localSigning.getProperty("storeFile"))
                storePassword = localSigning.getProperty("storePassword")
                keyAlias = localSigning.getProperty("keyAlias")
                keyPassword = localSigning.getProperty("keyPassword") ?: storePassword
            }
        }
    }

    buildTypes {
        debug { signingConfig = signingConfigs.findByName("local") ?: signingConfigs.getByName("debug") }
        release { signingConfig = signingConfigs.findByName("local") }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation("org.jsoup:jsoup:1.23.2")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.leanback:leanback-grid:1.0.0")
    implementation("com.github.bumptech.glide:glide:4.16.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.liulishuo.okdownload:okdownload:1.0.7")
    implementation("com.liulishuo.okdownload:okhttp:1.0.7")
}

import groovy.json.JsonOutput
import java.util.Properties

plugins {
    id("com.android.application")
}

val releaseKeystore = providers.environmentVariable("LITESAIL_RELEASE_KEYSTORE")
val releaseStorePassword = providers.environmentVariable("LITESAIL_RELEASE_STORE_PASSWORD")
val releaseKeyAlias = providers.environmentVariable("LITESAIL_RELEASE_KEY_ALIAS")
val releaseKeyPassword = providers.environmentVariable("LITESAIL_RELEASE_KEY_PASSWORD").orElse(releaseStorePassword)
val localProperties = providers.fileContents(rootProject.layout.projectDirectory.file("local.properties")).asText
    .map { contents -> Properties().apply { load(contents.reader()) } }

fun weatherSetting(name: String) = providers.environmentVariable(name)
    .map(String::trim)
    .filter(String::isNotEmpty)
    .orElse(localProperties.map { it.getProperty(name, "").trim() })
    .orElse("")

android {
    namespace = "com.joel.litesail"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.joel.litesail"
        minSdk = 35
        // Migrate local network access and re-test browsing before targeting Android 17.
        //noinspection OldTargetApi
        targetSdk = 35
        versionCode = 18
        versionName = "0.11.0"
        buildConfigField("String", "TENCENT_WEATHER_KEY", JsonOutput.toJson(weatherSetting("LITESAIL_TENCENT_WEATHER_KEY").get()))
        buildConfigField("String", "TENCENT_WEATHER_SK", JsonOutput.toJson(weatherSetting("LITESAIL_TENCENT_WEATHER_SK").get()))
    }

    buildFeatures {
        buildConfig = true
        viewBinding = true
    }

    val releaseSigning = releaseKeystore.orNull?.let { path ->
        signingConfigs.create("release") {
            storeFile = file(path)
            storePassword = releaseStorePassword.orNull
            keyAlias = releaseKeyAlias.orNull
            keyPassword = releaseKeyPassword.orNull
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }

        release {
            signingConfig = releaseSigning
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

androidComponents {
    onVariants { variant ->
        val output = variant.outputs.single()
        output.outputFileName.set(output.versionName.map { version -> "LiteSail-v$version.apk" })
    }
}

dependencies {
    implementation("androidx.activity:activity:1.9.3")
    implementation("androidx.webkit:webkit:1.13.0")
    implementation("com.google.zxing:core:3.5.4")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.ibm.icu:icu4j:75.1")
}

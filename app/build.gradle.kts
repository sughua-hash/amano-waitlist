import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 릴리스 태그(v1.2.3)에서 버전을 받는다. 없으면 기본값.
val appVersionName: String = (System.getenv("APP_VERSION") ?: "1.2.1").removePrefix("v")
val appVersionCode: Int = appVersionName.split(".").map { it.toIntOrNull() ?: 0 }.let {
    (it.getOrElse(0) { 0 }) * 10000 + (it.getOrElse(1) { 0 }) * 100 + (it.getOrElse(2) { 0 })
}

// 자동 업데이트를 확인할 GitHub 저장소 (owner/repo)
val updateRepo: String = System.getenv("UPDATE_REPO") ?: "sughua-hash/amano-waitlist"

// 서명: keystore.properties 가 있으면 그 키로, 없으면(CI) 환경변수로, 둘 다 없으면 debug 키.
val ksProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val ksFile = ksProps.getProperty("storeFile") ?: System.getenv("KEYSTORE_FILE")
val ksStorePw = ksProps.getProperty("storePassword") ?: System.getenv("KEYSTORE_PASSWORD")
val ksAlias = ksProps.getProperty("keyAlias") ?: System.getenv("KEY_ALIAS")
val ksKeyPw = ksProps.getProperty("keyPassword") ?: System.getenv("KEY_PASSWORD")
val hasReleaseKey = ksFile != null && ksStorePw != null && ksAlias != null && ksKeyPw != null

android {
    namespace = "kr.amano.waitlist"
    compileSdk = 34

    defaultConfig {
        applicationId = "kr.amano.waitlist"
        minSdk = 26
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersionName
        buildConfigField("String", "UPDATE_REPO", "\"$updateRepo\"")
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = rootProject.file(ksFile!!)
                storePassword = ksStorePw
                keyAlias = ksAlias
                keyPassword = ksKeyPw
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (hasReleaseKey) signingConfigs.getByName("release")
                            else signingConfigs.getByName("debug")
        }
    }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.11.0")
}

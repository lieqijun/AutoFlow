import java.security.KeyStore
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

/**
 * 签名信息优先从环境变量读取（CI 使用），其次读取根目录 keystore.properties（本地使用）。
 * 两者都没有时，release 包产出未签名 APK，构建不会失败。
 */
val signingProps = Properties().apply {
    val localFile = rootProject.file("keystore.properties")
    if (localFile.exists()) {
        localFile.inputStream().use { load(it) }
    }
}

fun secret(name: String): String? =
    System.getenv(name)?.takeIf { it.isNotBlank() }
        ?: signingProps.getProperty(name)?.takeIf { it.isNotBlank() }

/**
 * 解析 p12/jks 里的第一个私钥别名，省去手工配置 KEYSTORE_ALIAS。
 * 密码错误时返回 null，交由构建阶段报错。
 */
fun detectKeyAlias(file: File, password: String): String? = runCatching {
    val store = KeyStore.getInstance(file, password.toCharArray())
    store.aliases().toList().firstOrNull { store.isKeyEntry(it) }
}.getOrNull()

val keystoreFile: File? = runCatching {
    secret("KEYSTORE_FILE")?.let { File(it) }
}.getOrNull()?.takeIf { it.isFile && it.length() > 0 }

val keystoreStorePassword: String? = secret("KEYSTORE_PASSWORD")
val keystoreAlias: String? = secret("KEYSTORE_ALIAS")
    ?: keystoreFile?.let { f -> keystoreStorePassword?.let { detectKeyAlias(f, it) } }
val keystoreKeyPassword: String? = secret("KEYSTORE_KEY_PASSWORD") ?: keystoreStorePassword

val canSignRelease = keystoreFile != null && !keystoreStorePassword.isNullOrBlank() && !keystoreAlias.isNullOrBlank()

android {
    namespace = "com.lieqijun.autoflow"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.lieqijun.autoflow"
        minSdk = 24
        targetSdk = 35
        versionCode = 2
        versionName = "1.1.0"
    }

    signingConfigs {
        if (canSignRelease) {
            create("release") {
                storeFile = keystoreFile
                storePassword = keystoreStorePassword
                keyAlias = keystoreAlias
                keyPassword = keystoreKeyPassword
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/*.kotlin_module")
        }
    }

    lint {
        abortOnError = false
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
}

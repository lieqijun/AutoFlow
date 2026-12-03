import java.security.KeyStore
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

/* ------------------------------------------------------------------ */
/* 版本号：北京时间日期时间                                             */
/* ------------------------------------------------------------------ */

val beijingZone: ZoneId = ZoneId.of("Asia/Shanghai")
val buildTime: ZonedDateTime = ZonedDateTime.now(beijingZone)

/** 形如 2026.12.03-1141，CI 会通过 APP_VERSION_NAME 传入同一时刻的值保证文件名一致 */
val appVersionName: String = System.getenv("APP_VERSION_NAME")?.takeIf { it.isNotBlank() }
    ?: buildTime.format(DateTimeFormatter.ofPattern("yyyy.MM.dd-HHmm"))

/** versionCode 需单调递增且 < 2100000000：yyMMddHH，2099 年仍安全 */
val appVersionCode: Int = System.getenv("APP_VERSION_CODE")?.takeIf { it.isNotBlank() }?.toIntOrNull()
    ?: buildTime.format(DateTimeFormatter.ofPattern("yyMMddHH")).toInt()

/* ------------------------------------------------------------------ */
/* 签名：环境变量（CI） > keystore.properties（本地）                    */
/* ------------------------------------------------------------------ */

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

val canSignRelease =
    keystoreFile != null && !keystoreStorePassword.isNullOrBlank() && !keystoreAlias.isNullOrBlank()

// CI 强制要求签名包：拿不到密钥就在配置阶段直接失败，避免产出 unsigned 包混进 artifact
if (System.getenv("REQUIRE_SIGNING").toBoolean() && !canSignRelease) {
    throw GradleException(
        "REQUIRE_SIGNING=true 但签名信息不完整：请检查 KEYSTORE_FILE / KEYSTORE_PASSWORD / KEYSTORE_ALIAS"
    )
}

android {
    namespace = "com.lieqijun.autoflow"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.lieqijun.autoflow"
        minSdk = 24
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName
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
        }
        release {
            // 体积主要来自 Compose 运行时，R8 + 资源压缩后可压到原来的 1/4 左右
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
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
        buildConfig = false
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/*.kotlin_module",
                "/META-INF/*.version",
                "/META-INF/DEPENDENCIES",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
                "kotlin/**",
                "DebugProbesKt.bin",
                "**/*.kotlin_metadata",
                "kotlin-tooling-metadata.json",
                "META-INF/version-control-info.textproto"
            )
        }
    }

    lint {
        abortOnError = false
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")

    testImplementation("junit:junit:4.13.2")
}

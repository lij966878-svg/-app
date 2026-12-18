import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
}

// ---------------------------------------------------------------------------
// 从 local.properties 读取仓库信息与签名配置
//
// 为什么不写死在源码里：
//   · GitHub Token 一旦提交进仓库就等于公开（私有仓库也只有协作者可见，但仍然不该进版本历史）
//   · 签名 keystore 路径和密码同理
// local.properties 已在 .gitignore 里，只存在于本机。
// ---------------------------------------------------------------------------
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

fun prop(key: String, default: String = ""): String =
    (localProps.getProperty(key) ?: System.getenv(key) ?: default).trim()

/** 版本号集中在这里改，每次发版只动这两个值 */
val appVersionCode = 10017
val appVersionName = "1.0.17"

android {
    namespace = "com.opendays"
    // AGP 8.7.3 支持到 compileSdk 35；要升 36 需要 AGP 8.9+
    compileSdk = 35

    defaultConfig {
        applicationId = "com.opendays.countdown"
        minSdk = 23
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName
        vectorDrawables.useSupportLibrary = true
        // androidTest（迁移测试）必须指定 runner
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // 应用内更新所需：仓库地址 + 可选只读 Token
        // 留空则更新功能降级为「提示去 GitHub 手动下载」
        buildConfigField("String", "UPDATE_OWNER", "\"${prop("update.owner")}\"")
        buildConfigField("String", "UPDATE_REPO", "\"${prop("update.repo")}\"")
        buildConfigField("String", "UPDATE_TOKEN", "\"${prop("update.token")}\"")
        // 可选：改用自建 latest.json（公开仓库 / GitHub Pages），不需要 Token
        buildConfigField("String", "UPDATE_MANIFEST_URL", "\"${prop("update.manifestUrl")}\"")
    }

    // ------------------------------------------------------------------
    // 签名：release 用固定 keystore，保证后续版本能覆盖安装
    //
    // 重要：一旦发布过某个版本，这个 keystore 不能换 ——
    // 换了之后系统会拒绝安装（签名不一致），用户必须先卸载 = 数据全丢。
    //
    // 路径解析说明：storeFile 用 rootProject.file() 解析，
    // 这样 "release.jks" 指向仓库根目录，而不是 app/ 目录。
    // ------------------------------------------------------------------
    signingConfigs {
        create("release") {
            val storePath = prop("signing.storeFile")
            val storeFileRef = if (storePath.isNotEmpty()) rootProject.file(storePath) else null
            if (storeFileRef != null && storeFileRef.exists()) {
                storeFile = storeFileRef
                storePassword = prop("signing.storePassword")
                keyAlias = prop("signing.keyAlias")
                keyPassword = prop("signing.keyPassword")
            }
        }
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    buildTypes {
        debug {
            // 调试包用 debug 签名，包名加后缀避免和正式版冲突
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // 有 keystore 就用它，没有则退回 debug 签名（仅用于本地验证）
            signingConfig = if (prop("signing.storeFile").isNotEmpty()) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    sourceSets["main"].java.srcDirs("src/main/java")

    // schema 导出位置（配合 AppDatabase 的 exportSchema = true）
    ksp {
        arg("room.schemaLocation", "$projectDir/schemas")
    }

    // 迁移测试需要把 schema JSON 打包进 androidTest 资源
    sourceSets["androidTest"].assets.srcDirs("$projectDir/schemas")

    // 打包时排除不该进 APK 的东西
    packaging {
        resources.excludes += setOf(
            "META-INF/LICENSE*",
            "META-INF/NOTICE*",
            "META-INF/*.kotlin_module"
        )
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.activity:activity-ktx:1.9.3")

    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")

    // Room（原版用 Realm，这里换成 Room + 纯 Kotlin 实体）
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.google.code.gson:gson:2.11.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")

    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.room:room-testing:2.6.1")

    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.2")
}

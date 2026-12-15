// 插件版本 —— 用经过验证的组合，避免 Gradle/AGP/Kotlin 三者版本不兼容
plugins {
    // AGP 8.7.3 + Gradle 8.9 + Kotlin 2.0.21 + KSP 2.0.21-1.0.28 是官方验证过的组合
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("com.google.devtools.ksp") version "2.0.21-1.0.28" apply false
}

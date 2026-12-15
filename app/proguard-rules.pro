# ============================================================
# 混淆规则
# 核心算法类（com.opendays.core.*）不参与混淆 —— 它们是纯 Kotlin 逻辑，
# 保留可读命名便于日后维护与对照原版。
# ============================================================

# --- 核心算法：保留类名与公开方法 ---
-keep class com.opendays.core.** { *; }

# --- Room 实体：字段名必须保留（列名注解已固定，但反射仍需） ---
-keep class com.opendays.data.EventEntity { *; }
-keep class com.opendays.data.CategoryEntity { *; }
-keep @androidx.room.Entity class * { *; }

# --- ViewBinding 生成的 Binding 类 ---
-keep class com.opendays.databinding.** { *; }

# --- AppWidgetProvider / BroadcastReceiver 由系统按类名实例化 ---
-keep class * extends android.appwidget.AppWidgetProvider { *; }
-keep class * extends android.content.BroadcastReceiver { *; }

# --- Gson 序列化（备份用） ---
-keep class com.opendays.data.BackupModels** { *; }
-keepattributes Signature
-keepattributes *Annotation*
-dontwarn sun.misc.**

# --- Room ---
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# --- Kotlin 协程 ---
-keepclassmembers class kotlinx.coroutines.** { volatile <fields>; }
-dontwarn kotlinx.coroutines.**

# --- 保留行号，便于崩溃定位 ---
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

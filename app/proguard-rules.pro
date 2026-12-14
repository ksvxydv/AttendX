# AttendX R8 / ProGuard rules

# Preserve source file and line numbers for readable release stack traces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Required attributes for Kotlin metadata, kotlinx.serialization, Hilt, and Room
-keepattributes *Annotation*, InnerClasses, EnclosingMethod, Signature

# kotlinx.serialization (keep BackupModels & generated serializers intact for JSON export/import)
-keep,includedescriptorclasses class io.github.ksvxydv.attendx.data.backup.** { *; }
-keepclassmembers class io.github.ksvxydv.attendx.data.backup.** {
    *** Companion;
}
-keepclasseswithmembers class io.github.ksvxydv.attendx.data.backup.**$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class io.github.ksvxydv.attendx.data.backup.**$$serializer {
    *;
}

-keep,includedescriptorclasses class **$$serializer { *; }
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static final <1>$Companion Companion;
}
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1>$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1>$$serializer {
    *;
}

# Domain enums serialized by name in BackupModels & Room TypeConverters
-keepclassmembers enum io.github.ksvxydv.attendx.domain.model.* {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Room database & generated *_Impl reflection instantiation
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}
-keep class io.github.ksvxydv.attendx.data.local.AttendXDatabase_Impl { *; }
-dontwarn androidx.room.paging.**

# Hilt / Dagger entry points & Android components
-keep @dagger.hilt.EntryPoint interface * { *; }
-keep @dagger.hilt.android.AndroidEntryPoint class * { *; }
-keep @dagger.hilt.android.HiltAndroidApp class * { *; }
-keep class io.github.ksvxydv.attendx.platform.widget.AttendanceWidget$WidgetEntryPoint { *; }
-keep class io.github.ksvxydv.attendx.platform.widget.MidnightWidgetWorker$WorkerEntryPoint { *; }

# Jetpack Glance widgets & WorkManager workers
-keep public class * extends androidx.glance.appwidget.GlanceAppWidget
-keep public class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver {
    <init>();
}
-keep public class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keepclassmembers class * extends androidx.glance.appwidget.action.ActionCallback {
    <init>();
}

# Vico Compose M3 Charts
-keep class com.patrykandpatrick.vico.** { *; }
-dontwarn com.patrykandpatrick.vico.**

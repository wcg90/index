# ==============================================================================
# Index ProGuard / R8 Rules
# ==============================================================================

# ------------------------------------------------------------------------------
# Kotlinx Serialization
# ------------------------------------------------------------------------------
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.SerializationKt

-keep,includedescriptorclasses class com.index.app.**$$serializer { *; }
-keepclassmembers class com.index.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.index.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep @kotlinx.serialization.Serializable class com.index.app.** { *; }

-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}
-if @kotlinx.serialization.Serializable class ** {
    static **$Companion Companion;
}
-keepclasseswithmembers class <1>$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}

# ------------------------------------------------------------------------------
# Room Persistence Library
# ------------------------------------------------------------------------------
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class com.index.app.data.local.** { *; }
-keep @androidx.room.Dao class com.index.app.data.local.** { *; }
-keep class com.index.app.data.local.**_Impl { *; }
-dontwarn androidx.room.paging.**

# ------------------------------------------------------------------------------
# WorkManager
# ------------------------------------------------------------------------------
-keep class * extends androidx.work.CoroutineWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# ------------------------------------------------------------------------------
# Serialized Enums (Room, DataStore, Backups)
# ------------------------------------------------------------------------------
-keep enum com.index.app.domain.model.** { *; }
-keepclassmembers enum com.index.app.domain.model.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keep enum com.index.app.data.preferences.** { *; }
-keepclassmembers enum com.index.app.data.preferences.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# ------------------------------------------------------------------------------
# OkHttp & Coroutines
# ------------------------------------------------------------------------------
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.bouncycastle.**
-dontwarn kotlinx.coroutines.debug.**
-dontwarn com.google.android.gms.**

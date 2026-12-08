# kotlinx.serialization and Gson ship their own R8 full-mode consumer rules
# (META-INF/com.android.tools/r8/kotlinx-serialization-*.pro and META-INF/proguard/gson.pro),
# so no blanket keeps are needed for @Serializable models or Gson here.

# Room
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# WorkManager: keep the (Context, WorkerParameters) constructor used by WorkManager's default
# reflective factory as a fallback to LiveGlanceWorkerFactory
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# LiteRT-LM (JNI callbacks & reflective tool/JSON serialization)
-keep class com.google.ai.edge.litertlm.** { *; }
-dontwarn com.google.ai.edge.litertlm.**
-dontwarn com.google.gson.**

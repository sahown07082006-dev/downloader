# Kotlinx Serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.SerializationKt
-keep,includedescriptorclasses class com.downloader.core.model.**$$serializer { *; }
-keepclassmembers class com.downloader.core.model.** {
    *** Companion;
}

# Room & WorkManager / Hilt
-keep class * extends androidx.room.RoomDatabase
-keep class com.downloader.core.download.UidtDownloadJobService { *; }

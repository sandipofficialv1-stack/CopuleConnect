# CopuleConnect Release ProGuard / R8 Rules
# Preserves reflection, serialization, Firebase/Firestore POJOs, Google Sign-In,
# background services/receivers, and readable stack traces in release builds.

-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod, SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile

# Keep application BuildConfig & entry points
-keep class com.example.BuildConfig { *; }
-keep class com.example.MainActivity { *; }

# Keep all Firestore & domain data models for reflection deserialization (toObject / toObjects)
-keep class com.example.data.** { *; }
-keepclassmembers class com.example.data.** { *; }
-keep class com.example.admin.** { *; }
-keepclassmembers class com.example.admin.** { *; }

# Keep Firestore annotations and annotated members across any class
-keepclassmembers class * {
    @com.google.firebase.firestore.DocumentId *;
    @com.google.firebase.firestore.PropertyName *;
    @com.google.firebase.firestore.ServerTimestamp *;
    @com.google.firebase.firestore.Exclude *;
}

# Keep ViewModels and constructor factories
-keep class com.example.ui.viewmodel.** { *; }
-keep class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}

# Keep background services, receivers, overlay/telemetry helpers, and auto-updater
-keep class com.example.device.** { *; }
-keep class com.example.update.** { *; }

# Keep FileProvider for APK update installation and File Manager external open
-keep class androidx.core.content.FileProvider { *; }

# Keep Credential Manager & Google Identity Services classes
-keep class androidx.credentials.** { *; }
-keep class com.google.android.libraries.identity.googleid.** { *; }
-keep class com.google.firebase.** { *; }
-keep class com.google.android.gms.** { *; }

# Coroutines & JSON safety
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}
-keepclassmembers class org.json.** { *; }

# Suppress harmless warnings from third-party libraries
-dontwarn org.slf4j.**
-dontwarn java.lang.instrument.**
-dontwarn sun.misc.Unsafe
-dontwarn javax.annotation.**
-dontwarn com.google.errorprone.annotations.**

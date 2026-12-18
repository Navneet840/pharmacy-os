# PharmacyOS ProGuard / R8 keep rules for release builds

# Preserve line numbers and obfuscated source info for readable crash stack traces
-keepattributes SourceFile,LineNumberTable
-keepattributes Signature,InnerClasses,EnclosingMethod,Exceptions,*Annotation*
-renamesourcefileattribute SourceFile

# Domain models (Firestore reflection mapping & serialization)
-keep class com.example.domain.models.** { *; }
-keepclassmembers class com.example.domain.models.** {
    public *;
    <init>(...);
    <fields>;
}

# Firebase / Firestore / Auth / App Check
-keep class com.google.firebase.** { *; }
-dontwarn com.google.firebase.**
-keep class com.google.android.gms.** { *; }
-dontwarn com.google.android.gms.**
-keep class com.google.android.play.core.** { *; }
-dontwarn com.google.android.play.core.**

# Credential Manager & Google Sign-In
-keep class androidx.credentials.** { *; }
-dontwarn androidx.credentials.**
-keep class com.google.android.libraries.identity.googleid.** { *; }

# Keep App Check debug provider lookup safe when stripped in release builds
-dontwarn com.google.firebase.appcheck.debug.**

# Kotlin Coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

# ZXing QR & Barcode generation
-keep class com.google.zxing.** { *; }
-dontwarn com.google.zxing.**

# Preserve Compose / Navigation runtime classes
-keep class androidx.compose.runtime.** { *; }
-keep class androidx.navigation.** { *; }

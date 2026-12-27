# Keep Gson DTO field names (reflection-based parsing).
-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*
-keep class id.nextlaga.app.data.api.** { *; }
-keep class id.nextlaga.app.data.local.** { *; }

# Retrofit / OkHttp
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-dontwarn okhttp3.**
-dontwarn retrofit2.**
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}

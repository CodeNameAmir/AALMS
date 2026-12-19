# Logbook Release R8 / ProGuard Rules
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
-keepattributes SourceFile,LineNumberTable

# App data models, Supabase DTOs, Room entities, and Ktor server payloads
-keep class com.example.myapplication.data.model.** { *; }
-keep class com.example.myapplication.data.supabase.** { *; }
-keep class com.example.myapplication.data.UserManager$** { *; }
-keep class com.example.myapplication.data.LogDao$** { *; }
-keep class com.example.myapplication.service.** { *; }
-keep class com.example.myapplication.util.** { *; }

# Gson serialization & TypeTokens
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken
-keepclassmembers class * extends com.google.gson.TypeAdapter {
    <init>(...);
}

# Kotlinx Serialization
-keepclassmembers class * {
    *** Companion;
}
-keepclasseswithmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static ** serializer(...);
}
-keepclassmembers class **$Companion {
    *** serializer(...);
}

# Ktor Server & Client engines
-keep class io.ktor.** { *; }
-dontwarn io.ktor.**
-dontwarn kotlinx.atomicfu.**
-dontwarn org.slf4j.**
-dontwarn java.lang.management.**
-dontwarn javax.naming.**
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

# BCrypt
-keep class org.mindrot.jbcrypt.** { *; }

# Strip verbose, debug, and info logs in release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
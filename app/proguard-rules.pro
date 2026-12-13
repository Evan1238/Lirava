-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# Native JNI & JavaScript runtime
-keep class com.dokar.quickjs.** { *; }

# ONNX Runtime Android JNI (MODNet portrait matting & Real-ESRGAN HD enhance)
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# InnerTubeX serialized API models
-keep class com.metrolist.innertubex.models.** { *; }
-keepclassmembers class * {
    @kotlinx.serialization.SerialName <fields>;
}

-dontwarn androidx.media3.**
-dontwarn androidx.datastore.**
-dontwarn coil3.**
-dontwarn com.metrolist.innertubex.**
-dontwarn com.dokar.quickjs.**
-dontwarn io.ktor.**
-dontwarn kotlinx.serialization.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**
-dontwarn com.google.android.odml.**
-dontwarn com.google.android.libraries.**
-dontwarn org.tensorflow.**

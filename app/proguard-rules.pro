# Qing Gallery ProGuard / R8 rules
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# Room & Migrations
-keep class * extends androidx.room.RoomDatabase { *; }
-keepclassmembers class * extends androidx.room.RoomDatabase { *; }
-keep class io.github.wg2038.qinggallery.data.local.** { *; }

# ONNX Runtime MobileFaceNet
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# ML Kit Chinese OCR & Face Detection
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**

# osmdroid Footprints Map
-keep class org.osmdroid.** { *; }
-dontwarn org.osmdroid.**

# Media3 & Coil
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**
-dontwarn coil3.**
-dontwarn okio.**

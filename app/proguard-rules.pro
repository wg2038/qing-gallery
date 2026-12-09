# Qing Gallery ProGuard / R8 rules
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# Room & Migrations
-keep class * extends androidx.room.RoomDatabase { *; }
-keepclassmembers class * extends androidx.room.RoomDatabase { *; }
# Media3 & Coil
-dontwarn androidx.media3.**
-dontwarn coil3.**
-dontwarn okio.**

# Relay R8 / ProGuard rules for release builds

# Preserve readable stack traces (source file name anonymized for privacy).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Preserve generic signatures and Firestore/annotation metadata for reflection.
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Keep Firestore / reflection models annotated with @Keep and their members.
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class com.example.data.online.** {
    public <init>(...);
    <fields>;
    public <methods>;
}
-keep class com.example.data.online.** { *; }

# Keep Room-generated entities/DAOs metadata referenced via constructors if needed.
-keep class * extends androidx.room.RoomDatabase {
    public <init>();
}

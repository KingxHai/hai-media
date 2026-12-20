# R8-regels voor de release-build (kleinere APK). Alleen wat R8 niet zelf kan zien.

# Jellyfin SDK: modellen worden via kotlinx.serialization gelezen (gegenereerde serializers + enums met @SerialName)
-keep class org.jellyfin.sdk.model.** { *; }
-keepclassmembers class org.jellyfin.sdk.** { *** Companion; *** serializer(...); }

# kotlinx.serialization algemeen
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-keepclassmembers @kotlinx.serialization.Serializable class ** { *** Companion; *** serializer(...); }
-keepclasseswithmembers class **$$serializer { *; }
-dontnote kotlinx.serialization.**

# FFmpeg-audiodecoder (Media3 laadt de renderer via reflectie) en libass (JNI)
-keep class androidx.media3.decoder.ffmpeg.** { *; }
-keep class io.github.peerless2012.** { *; }

# slf4j: de SDK logt ermee; zonder binding geen waarschuwingen
-dontwarn org.slf4j.**

# Leesbare stacktraces in logcat
-keepattributes SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile

# libmpv (engine 2): JNI roept MPVLib en zijn observer-callbacks aan; de AAR houdt alleen MPVLib zelf
-keep class dev.jdtech.mpv.** { *; }

# Chromecast: Play-services maakt de OptionsProvider op naam aan (manifest meta-data)
-keep class nl.haidonovan.haimedia.player.cast.CastOptionsProvider { <init>(); *; }

# Release-hygiëne: Log.d/Log.v verdwijnen helemaal uit de release-build (Log.i/w/e blijven, zonder gevoelige data)
-assumenosideeffects class android.util.Log {
    public static int d(...);
    public static int v(...);
}

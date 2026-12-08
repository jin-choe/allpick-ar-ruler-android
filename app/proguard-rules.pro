# Keep Allpick AR Ruler, ARCore & AdMob classes intact
-keep class org.allpick.arruler.** { *; }
-keep class com.google.ar.core.** { *; }
-keep class com.google.ar.core.annotations.UsedByNative
-keep @com.google.ar.core.annotations.UsedByNative class *
-keepclassmembers class * {
    @com.google.ar.core.annotations.UsedByNative *;
}
-keepattributes *Annotation*
-dontwarn com.google.ar.core.**
-dontwarn com.google.android.gms.**
-dontwarn com.android.billingclient.**

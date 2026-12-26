# MediaPipe Tasks uses JNI + reflection on generated proto / AutoValue classes.
-keep class com.google.mediapipe.** { *; }
-keep class com.google.protobuf.** { *; }
-dontwarn com.google.mediapipe.**
-dontwarn org.checkerframework.**
-keepattributes *Annotation*, InnerClasses, Signature, RuntimeVisibleAnnotations

# Kotlin data classes used by the app (screens, settings) are safe to keep names.
-keepnames class com.kkmc.skin3d.** { *; }

# Compile-time-only annotation processing classes referenced by AutoValue generated code inside MediaPipe.
-dontwarn javax.annotation.processing.**
-dontwarn javax.lang.model.**
-dontwarn com.google.auto.value.**
-dontwarn autovalue.**

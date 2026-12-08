# JNA discovers Java classes and Vosk's native function names at runtime.
-dontwarn java.awt.*
-keep class com.sun.jna.** { *; }
-keep class * extends com.sun.jna.Structure { *; }
-keep class org.vosk.** { *; }

# ML Kit initializes recognizers through runtime component discovery and JNI.
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
-keep class com.google.firebase.components.** { *; }
-keep class com.k2fsa.sherpa.onnx.** { *; }

# Tesseract and Leptonica look up Java classes and fields by name from JNI.
-keep class com.googlecode.tesseract.android.** { *; }
-keep class com.googlecode.leptonica.android.** { *; }

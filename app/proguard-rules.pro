# Keep MLKit Chinese OCR classes invoked via reflection in OcrFallback
-keep class com.google.mlkit.vision.text.** { *; }
-keep class com.google.mlkit.vision.common.** { *; }
-keep class com.google.android.gms.tasks.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**

# Keep MLKit common & Firebase Components registrar chain for MlKitInitProvider
-keep class com.google.mlkit.** { *; }
-keep class com.google.firebase.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
-keepclassmembers class * implements com.google.firebase.components.ComponentRegistrar { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**

# app_process 入口类，只被命令行字符串引用，R8 看不到引用必须保留
-keep class com.agyapp.client.virtualdisplay.VirtualDisplayCommandMain { *; }

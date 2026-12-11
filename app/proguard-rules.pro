# Keep JavascriptInterface methods exposed to the Android WebView bridge
-keepclassmembers class com.bspsms.android.ChromeCompatBridge {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep readable stack traces useful but shrink everything else
-keepattributes SourceFile,LineNumberTable,*Annotation*
-renamesourcefileattribute SourceFile

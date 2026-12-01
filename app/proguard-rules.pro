# ProGuard rules for Kefir Messenger
-keepattributes *Annotation*
-keepclassmembers class com.kefir.messenger.MainActivity$AndroidBridge {
    @android.webkit.JavascriptInterface <methods>;
}

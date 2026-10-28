-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
-dontwarn javax.annotation.**

# Extractor uses Rhino's interpreter on Android; desktop-only adapters are unused.
# See TeamNewPipe/NewPipe app/proguard-rules.pro for upstream guidance.
-dontwarn org.mozilla.javascript.JavaToJSONConverters
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**
-keep class org.schabi.newpipe.extractor.timeago.patterns.** { *; }
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite {
    <fields>;
}

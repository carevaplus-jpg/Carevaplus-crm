# 3.2.0: the release build drops code nobody calls and speeds up the drawing library. Names stay as they
# are, and everything reached from native code or by name is kept whole.
-dontobfuscate
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,Exceptions,SourceFile,LineNumberTable
-keep class com.jithish.jarvis.* { *; }
-keep class !com.jithish.jarvis.ui.**,!com.jithish.jarvis.core.**,!com.jithish.jarvis.persona.**,com.jithish.jarvis.** { *; }
# 4.1.0: the pages, the thinking and the character are nobody's from outside, so their code may be tightened too. The engine stays
# as it is: the voices' native code calls back into it by name.
-keep,allowoptimization class com.jithish.jarvis.ui.** { *; }
-keep,allowoptimization class com.jithish.jarvis.core.** { *; }
-keep,allowoptimization class com.jithish.jarvis.persona.** { *; }
-keep class com.k2fsa.** { *; }
-keep class ai.onnxruntime.** { *; }
-keep class com.google.mediapipe.** { *; }
-keep class com.google.protobuf.** { *; }
# MediaPipe's log helper finds its caller by reading the stack, so nothing of it may be folded away.
-keep class com.google.common.flogger.** { *; }
-keepclasseswithmembernames,includedescriptorclasses class * { native <methods>; }
# Parts these libraries can use on a server or with an extra package, and that this app doesn't have.
-dontwarn javax.**
-dontwarn autovalue.shaded.**
-dontwarn com.google.auto.**
-dontwarn com.google.mediapipe.**
-dontwarn com.google.protobuf.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.dec.**
-dontwarn org.tukaani.xz.**
-dontwarn org.objectweb.asm.**
-dontwarn org.slf4j.**
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.osgi.**
-dontwarn java.lang.management.**

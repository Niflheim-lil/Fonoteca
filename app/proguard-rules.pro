# NewPipe Extractor (dal README ufficiale): Rhino esegue il JavaScript di YouTube per decifrare i flussi.
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
# Ottimizzatore di Rhino per Java desktop (jdk.dynalink): su Android Rhino gira interpretato.
-dontwarn jdk.dynalink.**

# NewPipe Extractor usa la riflessione per alcuni servizi e per nanojson.
-keep class org.schabi.newpipe.extractor.** { *; }
-dontwarn org.schabi.newpipe.extractor.**
-keep class com.grack.nanojson.** { *; }

# Classi Java desktop citate da librerie ma assenti su Android.
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn org.jsoup.**
-dontwarn com.google.re2j.**
-dontwarn org.slf4j.**

# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**

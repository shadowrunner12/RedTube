# Keep kotlinx.serialization serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class io.sadaftube.app.**$$serializer { *; }
-keepclassmembers class io.sadaftube.app.** {
    *** Companion;
}
-keepclasseswithmembers class io.sadaftube.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# NewPipeExtractor + Rhino JS engine + Jsoup
-keep class org.schabi.newpipe.extractor.** { *; }
-keep class org.mozilla.javascript.** { *; }
-dontwarn org.mozilla.javascript.**
-dontwarn org.mozilla.classfile.**
-dontwarn org.jsoup.**
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.animal_sniffer.**

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**

# Media3 / ExoPlayer
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# Room
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# QuackJS pure-Kotlin cipher/n solver
-keep class meow.nyx.quackjs.PlayerProgram { *; }
-keep class meow.nyx.quackjs.PlayerHints { *; }


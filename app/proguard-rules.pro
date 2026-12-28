# Names stay readable in error reports, and nothing that is looked up by name can get lost.
-dontobfuscate

# hbci4j and its XML parser load most of their classes by name.
-keep class org.kapott.** { *; }
-keep class org.hbci4java.** { *; }
-keep class org.apache.xerces.** { *; }
-keep class org.apache.xml.** { *; }

# Android has these classes too and prefers its own, so R8 must not change how they are called.
-keep class org.w3c.dom.** { *; }
-keep class org.xml.sax.** { *; }
-keep class javax.xml.** { *; }

# Parts of hbci4j that Android doesn't have and the app doesn't use; see fints/build.gradle.kts.
-dontwarn jakarta.xml.bind.**
-dontwarn org.glassfish.jaxb.**
-dontwarn java.awt.**
-dontwarn javax.swing.**
-dontwarn javax.smartcardio.**
-dontwarn org.apache.xml.resolver.**

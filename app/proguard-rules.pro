# JNI symbol names and native method dispatch are part of the public ABI.
-keep class cy.ionescu.mtr.engine.NativeBridge { *; }
-keepclasseswithmembernames class * { native <methods>; }

# UniFFI bindings reach the Rust library through JNA, by reflection: keep JNA and
# every generated binding type.
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.** { public *; }
-keep class io.github.hipotures.subdicta.ffi.** { *; }
-dontwarn java.awt.**

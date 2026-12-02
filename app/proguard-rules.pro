# Mail
-keep class javax.mail.** { *; }
-keep class com.sun.mail.** { *; }
-dontwarn java.awt.**
-dontwarn javax.activation.**
# Shizuku user service is created by reflection
-keep class dev.cliui.sys.ShellUserService { *; }
# commons-compress optional codecs
-dontwarn org.brotli.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.objectweb.asm.**

# SMB ve FTP kitaplıkları bazı sınıfları adlarıyla yükler.
-keep class jcifs.** { *; }
-keep class org.apache.commons.net.ftp.parser.** { *; }
-keep class org.bouncycastle.jcajce.provider.** { *; }
-keep class org.bouncycastle.jce.provider.** { *; }
-dontwarn org.slf4j.**
-dontwarn javax.naming.**
-dontwarn javax.security.auth.**
-dontwarn org.ietf.jgss.**
-dontwarn sun.security.**
-dontwarn javax.servlet.**
-dontwarn org.bouncycastle.**

# RAR kitaplığının yerel kodu sınıfları adlarıyla arar.
-keep class me.zhanghai.android.libarchive.** { *; }
# Arşiv kitaplığının kullanılmayan biçimleri
-dontwarn org.apache.commons.compress.**
-dontwarn org.objectweb.asm.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.dec.**
-dontwarn java.nio.file.**

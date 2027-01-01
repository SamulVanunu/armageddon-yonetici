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

# PDFBox-Android 2.0.27.0: JPX codec is optional and not bundled. Its decoder
# checks Class.forName and fails with MissingImageReaderException when absent.
# Our text extractor skips image XObjects; page editing clones compressed streams
# without decoding/encoding them. Native Android PdfRenderer handles previews;
# it may not display every JPX variant. Do not suppress other missing classes.
-dontwarn com.gemalto.jp2.JP2Decoder
-dontwarn com.gemalto.jp2.JP2Encoder

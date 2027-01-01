import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// İmza bilgileri keystore.properties dosyasından okunur. Bu dosya kaynak koda eklenmez.
val signing = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.armageddon.yonetici"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.armageddon.yonetici.wirelesspreview"
        minSdk = 24
        targetSdk = 36
        versionCode = 9
        versionName = "1.3.2-wireless-preview"
        // Bulut geçici olarak kapalı. Ortamda tanımlı olsa bile APK içine kimlik ekleme.
        listOf("DROPBOX_KEY", "ONEDRIVE_ID", "BOX_ID", "BOX_SECRET").forEach { buildConfigField("String", it, "\"\"") }
        buildConfigField("boolean", "GOOGLE_DRIVE", "false")
        buildConfigField("String", "UPDATE_URL", "\"" + ((findProperty("guncellemeAdresi") as String?) ?: "https://api.github.com/repos/SamulVanunu/armageddon-yonetici/releases/latest") + "\"")
    }
    androidResources { localeFilters += listOf("en", "tr") }

    signingConfigs {
        if (signing.containsKey("storeFile")) create("release") {
            storeFile = rootProject.file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // java.time ve java.nio.file Android 7'de yok; derleyici karşılığını ekler.
        isCoreLibraryDesugaringEnabled = true
    }
    kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
    // Dil uygulama içinden de değişebildiği için iki dil de her kurulumda bulunur.
    bundle { language { enableSplit = false } }
    buildFeatures { compose = true; buildConfig = true; aidl = true }
    packaging { resources { excludes += listOf("META-INF/*.kotlin_module", "META-INF/DEPENDENCIES", "META-INF/versions/**", "META-INF/BC*", "META-INF/*.md", "org/bouncycastle/pqc/**", "org/bouncycastle/x509/**") } }
    testOptions { unitTests { isIncludeAndroidResources = true; all { it.maxHeapSize = "2g"; it.testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL; it.systemProperty("robolectric.pixelCopyRenderMode", "hardware"); (findProperty("robolectricDir") as String?)?.let { d -> it.systemProperty("robolectric.offline", "true"); it.systemProperty("robolectric.dependency.dir", d) } } } }
    lint { abortOnError = true; disable += listOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi") }
}

// Robolectric runs on OpenJDK, not Android. Keep the Android JNI provider in the APK,
// and let the JVM tests use Robolectric's desktop Conscrypt provider.
configurations.matching {
    it.name.endsWith("UnitTestRuntimeClasspath", ignoreCase = true) ||
        it.name.endsWith("UnitTestCompileClasspath", ignoreCase = true)
}.configureEach {
    exclude(group = "org.conscrypt", module = "conscrypt-android")
}

dependencies {
    implementation("com.github.MuntashirAkon:libadb-android:3.1.1") {
        exclude(group = "org.bouncycastle", module = "bcprov-jdk15to18")
    }
    implementation("org.bouncycastle:bcprov-jdk18on:1.81")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.81")
    implementation("org.conscrypt:conscrypt-android:2.5.3")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation(platform("androidx.compose:compose-bom:2025.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.activity:activity-compose:1.12.1")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-ui:1.8.0")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-video:3.3.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.android.gms:play-services-auth:22.0.0")
    implementation("commons-net:commons-net:3.11.1")
    implementation("eu.agno3.jcifs:jcifs-ng:2.1.10")
    implementation("net.lingala.zip4j:zip4j:2.11.5")
    implementation("org.apache.commons:commons-compress:1.28.0")
    implementation("org.tukaani:xz:1.10")
    implementation("me.zhanghai.android.libarchive:library:1.1.6")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.robolectric:robolectric:4.16")
    testRuntimeOnly("org.conscrypt:conscrypt-openjdk-uber:2.5.2")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

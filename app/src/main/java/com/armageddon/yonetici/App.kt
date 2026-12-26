package com.armageddon.yonetici

import android.app.Application
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.crossfade
import coil3.video.VideoFrameDecoder
import com.armageddon.yonetici.data.Disk
import com.armageddon.yonetici.data.MediaIndex
import com.armageddon.yonetici.data.Prefs
import com.armageddon.yonetici.data.SafBridge
import com.armageddon.yonetici.data.ServerStore
import com.armageddon.yonetici.data.Vault
import com.armageddon.yonetici.data.Watch
import com.armageddon.yonetici.ops.Ops
import com.armageddon.yonetici.data.Identity
import com.armageddon.yonetici.data.Updater
import com.armageddon.yonetici.ops.AppHost
import com.armageddon.yonetici.ops.Nearby
import com.armageddon.yonetici.ops.NearbyService
import java.io.File

class App : Application(), SingletonImageLoader.Factory {
    val prefs by lazy { Prefs(this) }
    val vault by lazy { Vault(this) }
    val servers by lazy { ServerStore(this, vault) }
    val clouds by lazy { com.armageddon.yonetici.data.Clouds(this, servers) }
    val media by lazy { MediaIndex(this) }
    val ops by lazy { Ops(this) }
    val watch by lazy { Watch(this) }
    val updater by lazy { Updater(this) }
    private val identity by lazy { Identity.load(File(filesDir, "yakin")) }
    val nearby by lazy { Nearby(AppHost(this), { identity }).also { NearbyService.watch(this, it) } }
    /** Ekranda açık pencere var mı; yoksa gelen istek bildirimle sorulur. */
    @Volatile var front = false
    val saf by lazy { SafBridge(this).also { Disk.bridge = it } }
    /** ZIP içinden görüntülenen dosyaların ve dönüştürülen altyazıların geçici yeri. */
    val peekDir get() = File(cacheDir, "archive_open")

    /** Android TV, TV kutusu ya da dokunmatiği olmayan cihaz. */
    val looksLikeTv by lazy {
        val pm = packageManager
        (getSystemService(UiModeManager::class.java)?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION) ||
            pm.hasSystemFeature("android.software.leanback") || !pm.hasSystemFeature("android.hardware.touchscreen")
    }

    /**
     * Ayarlar'da seçilen dildeki metinler. Android 12 ve altında uygulama nesnesi seçilen dili değil
     * telefonun dilini kullanır, bu yüzden bildirim ve uyarı metinleri buradan alınır.
     */
    val loc: Context get() {
        val l = AppCompatDelegate.getApplicationLocales()[0] ?: return this
        return createConfigurationContext(Configuration(resources.configuration).apply { setLocale(l) })
    }

    override fun onCreate() {
        super.onCreate()
        // Uygulama beklenmedik kapandıysa kasadan açılmış geçici dosya kalmasın.
        Thread { vault.clearOpened(); peekDir.deleteRecursively() }.start()
    }

    override fun newImageLoader(context: PlatformContext) =
        ImageLoader.Builder(context).components { add(VideoFrameDecoder.Factory()) }.crossfade(true).build()
}

<p align="center"><img src="gorseller/ikon-512.png" width="112" alt="Armageddon Yönetici simgesi"></p>

# Armageddon Yönetici

Telefon, tablet ve Android TV için reklamsız dosya yöneticisi. Android 7.0 ve üstünde çalışır. Türkçe ve İngilizce.

**Güncel sürüm: 1.2.0** · [İndir](../../releases/latest)

<p>
<img src="gorseller/telefon-1.png" width="200" alt="Ana sayfa">
<img src="gorseller/telefon-3.png" width="200" alt="ZIP içinden dosya seçme">
<img src="gorseller/telefon-4.png" width="200" alt="Depolama analizi">
</p>
<p>
<img src="gorseller/tv-1.png" width="400" alt="TV ana sayfası">
<img src="gorseller/tv-2.png" width="400" alt="TV dosya listesi">
</p>

## Neler yapar
- **Dosyalar:** dahili hafıza, SD kart ve USB bellek; kopyalama, taşıma, çoklu seçim, sekmeler, favoriler
- **Arşivler:** ZIP oluşturma; ZIP, RAR, 7z ve TAR içine bakma, istediğin dosyayı çıkarma, parolalı ZIP ve 7z açma
- **Uygulamalar:** yüklü uygulamaları görme, kaldırma, APK’sını kaydetme ve paylaşma
- **Android TV:** kumandaya göre hazırlanmış ekranlar; aynı Wi-Fi üzerinden telefondan TV’ye 6 haneli kodla dosya gönderme
- **Yer açma:** depolama analizi, en büyük dosyalar, birebir aynı kopyalar, geri alınabilen çöp kutusu
- **Şifreli kasa:** AES-256; PIN ya da parmak iziyle açılır
- **Ağ:** SMB ile bilgisayar ve NAS, FTP ve FTPS ile sunucu

Reklam yok, hesap yok, veri toplama yok.

## Kurulum
1. [Son sürümden](../../releases/latest) `.apk` dosyasını indir. `.aab` dosyası yalnızca Google Play içindir.
2. Dosyayı aç. Android sorarsa bu kaynaktan kuruluma izin ver.
3. Uygulama ilk açılışta “Tüm dosyalara erişim” izni ister; dosyaları gösterip düzenleyebilmek için gereklidir.

Yeni sürüm eskisinin üstüne kurulur, ayarların silinmez.

## Derleme
Android Studio ile klasörü aç ve çalıştır, ya da:

    ./gradlew :app:testDebugUnitTest     # testler
    ./gradlew :app:assembleDebug         # deneme APK'sı
    ./gradlew :app:bundleRelease         # Play için AAB

`.github/workflows/derle.yml` her değişiklikte testleri çalıştırıp deneme APK'sı üretir. Yeni sürüm için Actions → Release → Run workflow deyip sürüm numarasını yaz.

## İmza
Yayın sürümü için proje köküne `keystore.properties` koy:

    storeFile=armageddon-yukleme.jks
    storePassword=...
    keyAlias=...
    keyPassword=...

Bu dosyayı ve .jks dosyasını kimseyle paylaşma, GitHub'a yükleme. `.gitignore` ikisini de dışarıda tutar.

## Kod düzeni
- `data/`: dosya işlemleri, çöp kutusu, arşivler (ZIP, RAR, 7z, TAR), TV'ye aktarım, USB izni, arama, kasa şifrelemesi, SMB/FTP
- `ops/`: uzun işlemler ve bildirim servisi
- `ui/`: ekranlar (`Tv*.kt` TV görünümü)
- `surumler/`: her sürümün notu (`1.2.0.md` gibi); Release iş akışı bunu kullanır

## Lisans notu
SMB desteği jcifs-ng kitaplığından gelir (LGPL 2.1). Kitaplık değiştirilmeden kullanılır ve küçültmede sınıf adları korunur. Uygulama içindeki Lisanslar sayfası kaldırılmamalıdır.

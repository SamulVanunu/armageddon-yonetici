<p align="center"><img src="gorseller/ikon-512.png" width="112" alt="Armageddon Yönetici simgesi"></p>

# Armageddon Yönetici

Telefon, tablet ve Android TV için reklamsız dosya yöneticisi. Android 7.0 ve üstünde çalışır. Türkçe ve İngilizce.

**Güncel sürüm: 1.3.1** · [Son APK’yı indir](https://github.com/SamulVanunu/armageddon-yonetici/releases/latest/download/Armageddon-Yonetici.apk) · [Bütün sürümler](../../releases)

<p>
<img src="gorseller/telefon-1.png" width="200" alt="Ana sayfa">
<img src="gorseller/telefon-2.png" width="200" alt="Yakındaki cihaza dosya gönderme">
<img src="gorseller/telefon-3.png" width="200" alt="ZIP içinden dosya seçme">
<img src="gorseller/telefon-4.png" width="200" alt="Depolama analizi">
</p>
<p>
<img src="gorseller/tv-1.png" width="400" alt="TV ana sayfası">
<img src="gorseller/tv-2.png" width="400" alt="TV dosya listesi">
</p>

## Neler yapar
- **Dosyalar:** dahili hafıza, SD kart ve USB bellek; kopyalama, taşıma, çoklu seçim, sekmeler, favoriler
- **Arşivler:** ZIP oluşturma; ZIP, RAR, 7z ve TAR içine bakma, istediğin dosyayı çıkarma, parolalı ZIP, 7z ve RAR açma
- **Yakındakine gönder:** aynı Wi-Fi’daki telefon, TV ve bilgisayarla dosya alıp gönderme; [LocalSend](https://localsend.org) ile uyumlu, uygulaması olmayan cihaza karekodla gönderme, iPhone ya da bilgisayarın tarayıcısından alma
- **Uygulamalar:** yüklü uygulamaları görme, kaldırma, paylaşma; seçilen klasöre toplu yedekleme ve yedekten kurma
- **Android TV:** kumandaya göre hazırlanmış ekranlar
- **Yer açma:** depolama analizi, en büyük dosyalar, birebir aynı kopyalar, geri alınabilen çöp kutusu, istersen kalıcı silme
- **Şifreli kasa:** AES-256; PIN ya da parmak iziyle açılır
- **Bulut:** Nextcloud, Yandex Disk, pCloud ve WebDAV sunan diğer hizmetler; birden çok hesap, yükleme, indirme, dosyayı doğrudan açma. Telefondaki Drive, OneDrive ve Dropbox uygulamalarından giriş yapmadan dosya alma ve oraya kaydetme
- **Ağ:** SMB ile bilgisayar ve NAS, FTP ve FTPS ile sunucu

Reklam yok, üyelik yok, veri toplama yok. Dosyalar cihazdan cihaza şifreli gider, araya sunucu girmez. Bulut hesabını sen eklersin; şifre telefonunda şifreli saklanır ve yalnız o hizmete gönderilir. Karekodla ve tarayıcıyla aktarımda bağlantı şifresizdir, yalnız güvendiğin ağda kullan.

## Kurulum
1. [Son APK’yı](https://github.com/SamulVanunu/armageddon-yonetici/releases/latest/download/Armageddon-Yonetici.apk) indir. Bu adres hep son sürümü verir.
2. Dosyayı aç. Android sorarsa bu kaynaktan kuruluma izin ver.
3. Uygulama ilk açılışta “Tüm dosyalara erişim” izni ister; dosyaları gösterip düzenleyebilmek için gereklidir.

Yeni sürüm eskisinin üstüne kurulur, ayarların silinmez. 1.3.0’dan sonra yeni sürümler uygulamanın içinden de haber verilir ve kurulur.

## Derleme
Android Studio ile klasörü aç ve çalıştır, ya da:

    ./gradlew :app:testDebugUnitTest     # testler
    ./gradlew :app:assembleDebug         # deneme APK'sı
    ./gradlew :app:bundleRelease         # Play için AAB

`.github/workflows/derle.yml` her değişiklikte testleri çalıştırıp deneme APK'sı üretir. Yeni sürüm için Actions → Release → Run workflow deyip sürüm numarasını yaz.

## Bulut hizmetleri
Google Drive, Dropbox, OneDrive ve Box kodu hazırdır, ama bu hizmetler uygulamanın onlara bir kez kaydedilmesini ister. Google Drive tam erişimle (`drive` kapsamı) çalışır: bütün dosyalar, paylaşılanlar, ortak drive’lar, taşıma, kopyalama, ad değiştirme ve kota. Google bu kapsam için uygulamayı doğrulamak ister; doğrulanana kadar en çok 100 kullanıcı bağlanabilir. Ana sayfa ve gizlilik politikası `docs/` klasöründedir. Kimliği `bulut.properties` içinde boş olan hizmet uygulamada görünmez. Box’ın gizli anahtarı dosyaya yazılmaz, `BOX_SECRET` adıyla GitHub secret olarak eklenir. Dönüş adresi hepsinde `com.armageddon.yonetici://bulut`.

## İmza
Yayın sürümü için proje köküne `keystore.properties` koy:

    storeFile=armageddon-yukleme.jks
    storePassword=...
    keyAlias=...
    keyPassword=...

Bu dosyayı ve .jks dosyasını kimseyle paylaşma, GitHub'a yükleme. `.gitignore` ikisini de dışarıda tutar.

## Teşekkür
Fikirleriyle katkıda bulunanlar: umutavcilar (Telegram)

## Kod düzeni
- `data/`: dosya işlemleri, çöp kutusu, arşivler (ZIP, RAR, 7z, TAR), uygulama yedeği, güncelleme, USB izni, arama, kasa şifrelemesi, SMB/FTP, bulut (`Cloud.kt`, `Clouds.kt`, Google Drive için `Drive.kt`), Android dosya seçicisi (`Picked.kt`), şifreli RAR (`RarKey.kt`)
- `ops/`: uzun işlemler, yakındaki cihazlarla aktarım (`Nearby.kt`, LocalSend protokolü 2), tarayıcıdan alma (`WebDrop.kt`) ve bildirim servisleri
- `ui/`: ekranlar (`Tv*.kt` TV görünümü)
- `surumler/`: her sürümün notu (`1.3.1.md` gibi, `<!-- tr -->` ve `<!-- en -->` bölümleriyle); Release iş akışı ve uygulama içindeki güncelleme penceresi bunu kullanır

## Lisans notu
SMB desteği jcifs-ng kitaplığından gelir (LGPL 2.1). Kitaplık değiştirilmeden kullanılır ve küçültmede sınıf adları korunur. Uygulama içindeki Lisanslar sayfası kaldırılmamalıdır.

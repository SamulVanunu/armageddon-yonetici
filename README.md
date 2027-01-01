<p align="center"><img src="gorseller/ikon-512.png" width="112" alt="Armageddon Yönetici simgesi"></p>

# Armageddon Yönetici

Telefon, tablet ve Android TV için reklamsız dosya yöneticisi. Android 7.0 ve üstünde çalışır. Türkçe ve İngilizce.

[Son APK’yı indir](https://github.com/SamulVanunu/armageddon-yonetici/releases/latest/download/Armageddon-Yonetici.apk) · [Bütün sürümler](../../releases)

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

## 1.3.2 sürümündeki değişiklikler

[1.3.2 sürüm notları](surumler/1.3.2.md) dosya çakışmalarını, APK karşılaştırmasını, klasör erişimini, ana ekran ve TV değişikliklerini açıklar.

### Android/data ve Android/obb

Android 11 ve üstünde sistem bu klasörlerin seçilmesini engelleyebilir. İçerik kısmen görünüyorsa **Klasör erişimi** seçeneğini aç. Liste boşsa erişim ekranı kendiliğinden açılır. Sistem izin verirse **Klasör seç** ile ilgili klasörü seçebilir, sonrasında kayıtlı klasörlerden dosya seçip İndirilenler’e kopyalayabilirsin. Kayıtlı izin yalnızca okuma içindir ve başka uygulamaların izinlerini kullanmaz.

Seçim kapalıysa ilgili uygulamanın dışa aktarma özelliğini kullan. [Android’in klasör kısıtlamaları](https://developer.android.com/training/data-storage/shared/documents-files#directory-access-restrictions) cihaz ve sistem sürümüne göre erişimi sınırlayabilir.

## Neler yapar
- **Dosyalar:** dahili hafıza, SD kart ve USB bellek; kopyalama, taşıma, çoklu seçim, sekmeler, favoriler
- **Arşivler:** ZIP oluşturma; ZIP, RAR, 7z ve TAR içine bakma, istediğin dosyayı çıkarma, parolalı ZIP, 7z ve RAR açma
- **Yakındakine gönder:** aynı Wi-Fi’daki telefon, TV ve bilgisayarla dosya alıp gönderme; [LocalSend](https://localsend.org) ile uyumlu, uygulaması olmayan cihaza karekodla gönderme, iPhone ya da bilgisayarın tarayıcısından alma
- **Uygulamalar:** yüklü uygulamaları görme, kaldırma, paylaşma; seçilen klasöre toplu yedekleme ve yedekten kurma
- **Android TV:** kumandaya göre hazırlanmış ekranlar
- **Yer açma:** depolama analizi, en büyük dosyalar, birebir aynı kopyalar, geri alınabilen çöp kutusu, istersen kalıcı silme
- **Şifreli kasa:** AES-256; PIN ya da parmak iziyle açılır
- 1.3.2 sürümünde bulut bağlantıları geçici olarak kapalı. Mevcut hesaplar silinmez.
- **Ağ:** SMB ile bilgisayar ve NAS, FTP ve FTPS ile sunucu

Reklam yok. Yerel dosyaları yönetmek için üyelik gerekmez.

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

## İmza
Yayın sürümü için proje köküne `keystore.properties` koy:

    storeFile=armageddon-yukleme.jks
    storePassword=...
    keyAlias=...
    keyPassword=...

Bu dosyayı ve .jks dosyasını kimseyle paylaşma, GitHub'a yükleme. `.gitignore` ikisini de dışarıda tutar.

## Teşekkür
Uygulama desteği: Umut Avcılar (@umutavcilar, Telegram). Yeni özelliklere ve fikirleriyle geliştirmeye katkıda bulunduğu için teşekkür ederiz.

## Kod düzeni
- `data/`: dosya işlemleri, çöp kutusu, arşivler (ZIP, RAR, 7z, TAR), uygulama yedeği, güncelleme, USB izni, arama, kasa şifrelemesi, SMB/FTP, bulut (`Cloud.kt`, `Clouds.kt`, Google Drive için `Drive.kt`), Android dosya seçicisi (`Picked.kt`), şifreli RAR (`RarKey.kt`)
- `ops/`: uzun işlemler, yakındaki cihazlarla aktarım (`Nearby.kt`, LocalSend protokolü 2), tarayıcıdan alma (`WebDrop.kt`) ve bildirim servisleri
- `ui/`: ekranlar (`Tv*.kt` TV görünümü)
- `surumler/`: her sürümün notu (`1.3.2.md` gibi, `<!-- tr -->` ve `<!-- en -->` bölümleriyle); Release iş akışı ve uygulama içindeki güncelleme penceresi bunu kullanır

## Lisans notu
SMB desteği jcifs-ng kitaplığından gelir (LGPL 2.1). Kitaplık değiştirilmeden kullanılır ve küçültmede sınıf adları korunur. Uygulama içindeki Lisanslar sayfası kaldırılmamalıdır.

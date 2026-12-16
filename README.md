# YurtNet

Yurt Wi-Fi ağının (GSBWIFI) giriş sayfasına arka planda kendisi giriş yapan bir Android uygulaması.

**Resmi değildir. GSB/KYK ile bağlantısı yoktur.**

## Ne yapar

- Yurt Wi-Fi'ına bağlandığında portala otomatik giriş yapar.
- Kalan kotayı gösterir (en sık 5 dakikada bir yeniler).
- Oturum düşerse ya da portal seni attıysa yeniden bağlanır. Yanlış şifreyle hesap kilitlenmesin diye, şifre reddedilirse otomatik bağlanma durur ve sana bildirilir.
- Birden fazla profil tutar; profil değiştirirken önce eski oturumu kapatır.
- "Son Hareketler" listesini portalın dağınık çıktısından temizleyerek gösterir.
- Hız testi yapar.
- Ana ekran widget'ı sunar (durum ve kota, önbellekten çizilir).
- Yemek menüsünü gösterir.
- Bağlantı kalitesi geçmişini tutar.
- Kota için uyarı bildirimleri verir.
- Arayüz Türkçe ve İngilizce.

Uygulama portala yalnızca Wi-Fi ağı üzerinden istek atar; mobil veriye düşmez. GSBWIFI'a bağlı değilken "GSBWIFI'a bağlı değilsin" der.

## Kimlik bilgileri nasıl saklanır

TC kimlik numarası ve şifre telefonda, Android Keystore'daki anahtarla şifrelenerek tutulur. Başka bir yere yazılmaz, yedeğe alınmaz (`allowBackup=false`). Yalnızca `https://wifi.gsb.gov.tr/` adresine, giriş yapmak için gönderilir.

Analitik, çökme raporu ve reklam SDK'sı yoktur.

## Ağ hedefleri

Uygulamanın istek gönderdiği adreslerin tamamı bunlardır:

| Adres | Ne için |
| --- | --- |
| `https://wifi.gsb.gov.tr/` | Giriş, çıkış, kota, Son Hareketler (TC ve şifre yalnızca buraya gider) |
| `connectivitycheck.gstatic.com` | İnternet erişimi yoklaması (düz HTTP; giriş sayfası yakalamayı algılamak için bilerek böyle, uygulamadaki tek açık metin istisnası) |
| `speed.cloudflare.com` | Hız testi |
| `api.github.com`, `github.com`, `release-assets.githubusercontent.com` | Güncelleme kontrolü ve APK indirme (GitHub indirmeyi son adrese yönlendirir) |
| `raw.githubusercontent.com` | Yalnızca yemek menüsü JSON dosyaları |

## İzinler

İstediği izinler:

- `INTERNET`, `ACCESS_NETWORK_STATE`: portala ve yukarıdaki adreslere istek için.
- `FOREGROUND_SERVICE` (+ `SPECIAL_USE`, `DATA_SYNC`): yeniden bağlanma servisi ve "şimdi kontrol et" işi için.
- `POST_NOTIFICATIONS`: durum ve uyarı bildirimleri için. Verilmezse uygulama çalışır, bildirim görünmez.
- `WAKE_LOCK`: arka plan işleri için (WorkManager ekler).
- `RECEIVE_BOOT_COMPLETED`: telefon açılınca Wi-Fi izlemesini yeniden kurmak için.
- `REQUEST_INSTALL_PACKAGES`: uygulamanın kendi güncellemesini kurmak için.

İstemediği izinler: konum, kişiler, depolama, mikrofon, kamera. VPN kurmaz.

## Kurulum

1. [Releases](https://github.com/yYusufAk/yurtnet/releases) sayfasından son sürümün APK dosyasını indir.
2. Telefonda "bilinmeyen kaynaklardan yüklemeye izin ver" ayarını, APK'yı açacağın uygulama (tarayıcı ya da dosya yöneticisi) için aç.
3. APK'yı aç ve kur. Sonraki güncellemeleri uygulama kendisi kontrol eder.

## Yemek menüsü

Menülerin resmî bir kaynağı yok. Uygulama menüleri bu deponun [menus/](menus/) klasöründen okur; `scripts/fetch_menus.py` onları GitHub Actions ile gayriresmî [kykyemek.net](https://kykyemek.net) ve [kykyurtmenu.com](https://kykyurtmenu.com) sitelerinden günceller. Sitenin sahibiyseniz ve verinin burada durmasını istemiyorsanız bir issue açın, kaldırılır. APK içinde ayrıca Samsun'un bir kopyası vardır (`app/src/main/assets/menus/`).

## Kaynaktan derleme

Gerekenler: JDK 17 ve Android SDK (platform 36).

```
export JAVA_HOME=/yol/jdk-17
export ANDROID_HOME=/yol/android-sdk
./gradlew :core:test :app:testDebugUnitTest :app:lintDebug
./gradlew :app:assembleDebug
```

İmzalı release için `app/keystore.properties.example` dosyasını `app/keystore.properties` olarak kopyalayıp kendi anahtarının bilgileriyle doldur (bu dosya ve `.jks` git'e girmez). Windows'ta bile `storeFile` yolunda `/` kullan; `\` .properties dosyasında kaçış karakteridir. Dosya yoksa `:app:assembleRelease` imzasız APK üretir.

Fork'layıp kendi anahtarınla derlersen, güncelleyici hâlâ `yYusufAk/yurtnet` deposuna bakar ve imza farklı olduğu için oradaki güncellemeler kurulmaz. Fork'ta `UpdateChecker.kt` içindeki `REPO` sabitini kendi deponla değiştir.

## Yayın kontrol listesi (Releasing)

1. `app/build.gradle.kts` içinde `versionCode` değerini her yayında artır (uygulamanın güncelleyicisi `versionCode` karşılaştırır), `versionName`'i güncelle.
2. Her sürümde aynı imza anahtarını kullan: güncelleme eski APK'nın üzerine kurulur, farklı anahtar "güncelleme kurulamadı" demektir. `release.jks` ve `keystore.properties` dosyalarını (parola dahil) depo dışında yedekle.
3. Testleri çalıştır: `./gradlew :core:test :app:testDebugUnitTest :app:lintDebug`.
4. İmzalı release paketini hazırla: `./gradlew :app:packageGithubRelease`. Bu görev release'i derler, imzayı `apksigner` ile doğrular (imzasızsa hata verir) ve `app/build/dist/` içine güncelleyicinin beklediği iki dosyayı yazar: `yurtnet-<versionName>.apk` ve `SHA256SUMS` (`<sha256>  yurtnet-<versionName>.apk` satırı). Dosyaları elle yeniden adlandırma ve özet üretme.
5. `app/build/outputs/mapping/release/mapping.txt` dosyasını sürümle birlikte sakla (yoksa release hata izleri okunmaz).
6. `vX.Y.Z` etiketini at (`X.Y.Z`, `versionName` ile aynı olmalı).
7. GitHub'da bu etiketle bir Release oluştur: taslak (draft) ya da ön sürüm (pre-release) **olmasın**, güncelleyici onları yok sayar. `app/build/dist/` içindeki **iki dosyayı da** (`yurtnet-X.Y.Z.apk` ve `SHA256SUMS`) ekle. Güncelleyici `yYusufAk/yurtnet` deposunun son sürümüne bakar; biri eksikse ya da adı farklıysa kimse güncelleme almaz.
8. Android 12+ cihazlarda sessiz güncelleme, uygulamanın daha önce kendi kurduğu bir sürümün üzerine gelen güncellemede çalışır (`UPDATE_PACKAGES_WITHOUT_USER_ACTION`); ilk kurulumdan sonraki ilk güncellemede bir onay istenebilir.

## Lisans

MIT, bkz. [LICENSE](LICENSE).

## English

YurtNet is an unofficial Android app that logs into the Turkish KYK dormitory Wi-Fi captive portal (GSBWIFI) in the background, shows your remaining quota, and reconnects when the session drops. Credentials stay on the device, encrypted with the Android Keystore, and are only sent to `https://wifi.gsb.gov.tr/`. There is no analytics, crash reporting or ads. The UI is available in Turkish and English. Not affiliated with GSB/KYK.

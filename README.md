<div align="center">

# YurtNet

**KYK yurdundaki GSBWIFI'a senin yerine giriş yapan Android uygulaması.**

Şifre yazma ekranıyla uğraşma, kotanı gör, akşam ne yemek var bil.

<br>

<img src="docs/screenshots/ana-sayfa.png" width="23%" alt="Ana sayfa: bağlantı durumu, kalan kota ve bugünün yemeği">
<img src="docs/screenshots/yemek.png" width="23%" alt="Yemek menüsü ve favori yemek ekleme düğmesi">
<img src="docs/screenshots/ayarlar.png" width="23%" alt="Ayarlar: yemek bildirimi saatleri">
<img src="docs/screenshots/araclar.png" width="23%" alt="Araçlar: hız testi, yoğunluk saatleri, son hareketler">

<br>

<a href="https://github.com/yYusufAk/yurtnet/releases/latest"><img src="https://img.shields.io/github/v/release/yYusufAk/yurtnet?style=flat-square&color=2FA98C&label=s%C3%BCr%C3%BCm" alt="sürüm"></a>
<a href="https://github.com/yYusufAk/yurtnet/releases"><img src="https://img.shields.io/github/downloads/yYusufAk/yurtnet/total?style=flat-square&color=2FA98C&label=indirme" alt="indirme"></a>
<img src="https://img.shields.io/badge/Android-8%2B-2FA98C?style=flat-square&logo=android&logoColor=white" alt="Android 8+">
<a href="LICENSE"><img src="https://img.shields.io/badge/lisans-MIT-2FA98C?style=flat-square" alt="MIT"></a>

<p>
  <a href="README.en.md">English</a> ·
  <a href="https://github.com/yYusufAk/yurtnet/releases/latest">İndir</a> ·
  <a href="#ozellikler">Özellikler</a> ·
  <a href="#kurulum">Kurulum</a> ·
  <a href="#sss">Sık sorulanlar</a> ·
  <a href="#derleme">Derleme</a>
</p>

</div>

---

> [!NOTE]
> YurtNet resmî bir uygulama değildir. GSB ya da KYK ile bir bağlantısı yoktur.

## ⚡ Neden YurtNet?

<img align="right" src="docs/screenshots/baglanma.webp" width="300" alt="Bağlan düğmesine basılıyor ve 1,4 saniyede GSBWIFI'a bağlanılıyor">

Normalde her seferinde: tarayıcıyı aç, giriş sayfasının gelmesini bekle, TC'ni yaz, şifreni yaz, giriş yap.

YurtNet ile: **Bağlan**'a bas.

Genelde **2 saniyenin altında** internettesin. Çoğu zaman basmana bile gerek kalmaz, GSBWIFI'a girince kendisi bağlanır.

<sub>Yandaki kayıt gerçek hızında. Yoğun saatlerde biraz daha uzun sürebilir.</sub>

<br clear="right">

## 👋 Neden yaptım?

Yurtta internete her bağlanışımda TC ve şifre girmekten sıkıldım, ben de tek dokunuşla bağlanan bir uygulama yaptım. İçine yemek menüsünü de ekledim: akşam yemeği yaklaşınca, uygulamaya girmeme bile gerek kalmadan menüyü bana bildirim olarak gönderiyor.

<a name="ozellikler"></a>

## ✨ Neler yapıyor?

**📶 İnternet**
- GSBWIFI'a girince kendiliğinden giriş yapar
- Oturum düşerse tekrar bağlanır
- Tek dokunuşla bağlan, tek dokunuşla kes
- Birden fazla hesap ekleyebilirsin

**📊 Kota**
- Kalan internetin ve sosyal medya kotan ana sayfada
- Kotan azalınca haber verir (kaç GB kalınca, sen seçersin)
- Uygulamayı açmadan görmek istersen ana ekran widget'ı var

**🍽️ Yemek**
- İlindeki yurtların kahvaltı ve akşam yemeği menüsü
- Akşam yemeğinden önce bildirim (saatini sen seçersin, kahvaltı için de açabilirsin)
- Menünün altındaki **⭐ Favori yemeğini ekle** ile sevdiklerini yıldızla. Çıktıkları gün bildirimde yazar, ana sayfadaki menü de sarı çerçeveyle belli olur
- Favorilerini aynı yerdeki **Favorilerim** sekmesinde görür, istediğini kaldırırsın

**🧰 Diğer**
- Şifreni unuttuysan e-Devlet'ten aldığın geçici şifreyle yenisini uygulamadan belirle
- Hız testi
- GSBWIFI günün hangi saatlerinde daha iyi çekiyor
- Geçmiş oturumların
- Açık ve koyu tema, Türkçe ve İngilizce

<a name="kurulum"></a>

## 📲 Nasıl kurulur?

1. **[Son sürüm sayfasından](https://github.com/yYusufAk/yurtnet/releases/latest)** `.apk` ile biten dosyayı telefonuna indir.
2. Dosyayı aç. Android *"bu kaynaktan yüklemeye izin ver"* diye sorarsa izin ver.
3. YurtNet'i aç, GSBWIFI kullanıcı adın ve şifrenle bir profil ekle.

> [!TIP]
> **"Play Protect" uyarısı çıkarsa korkma.** Android bunu Play Store'dan gelmeyen, henüz tanımadığı uygulamalarda gösterebilir.
> - **"Uygulamayı tara"** diyorsa taramasını bekle, sonra yükle.
> - **"Engellendi"** diyorsa *Diğer ayrıntılar* → *Yine de yükle*.
>
> Yazılar telefondan telefona biraz değişebilir. Bunu yalnızca dosyayı bu sayfadan indirdiysen yap.

Hepsi bu. Yeni sürüm çıkınca uygulama kendisi bulur.

### Xiaomi, Redmi ya da POCO kullanıyorsan

Bu telefonlar arka plandaki uygulamaları kapatmayı sever. İki ayar yeterli, ikisi de uygulamanın içinde **Ayarlar → Arka planda çalışma izni** altında:

1. **Otomatik başlatma:** *Ayarı aç* düğmesi "Arka planda otomatik başlatma" listesini açar. Listede YurtNet'i bul ve aç.
2. **Pil:** YurtNet için *Kısıtlama yok* seç.

<a name="sss"></a>

## 🙋 Sık sorulanlar

<details>
<summary><b>"Bağlanılamadı" diyor ya da hiç bağlanmıyor</b></summary>

<br>

En sık iki sebep:

- **Özel DNS açık.** Yurdun giriş sayfasının adresini yalnızca yurdun kendi DNS'i bilir. Telefonun ayarlarında *Özel DNS*'i ara ve **Otomatik** ya da **Kapalı** yap.
- **VPN açık.** Bağlanana kadar kapat.

İkisinden biri açıksa YurtNet ana sayfada seni uyarır.

</details>

<details>
<summary><b>Şifrem güvende mi?</b></summary>

<br>

Evet. TC numaran ve şifren yalnızca telefonunda, Android Keystore ile şifrelenmiş olarak durur ve yalnızca `wifi.gsb.gov.tr` adresine, giriş yapmak için gönderilir. Bizim bir sunucumuz yok. Analitik, reklam ya da takip kodu da yok. Kodun tamamı bu sayfada, isteyen bakabilir.

</details>

<details>
<summary><b>Yanlış şifre girersem hesabım kilitlenir mi?</b></summary>

<br>

Şifre reddedilirse uygulama denemeyi bırakır ve sana haber verir. Arka arkaya yanlış şifre göndermez.

</details>

<details>
<summary><b>İlimin yemek menüsü yok</b></summary>

<br>

Yurdundaki listenin fotoğrafını **[buradan gönder](https://github.com/yYusufAk/yurtnet/issues/new?template=menu.yml)**, ekleyelim. Anlatımı [menus/README.md](menus/README.md) dosyasında.

</details>

<details>
<summary><b>Menü yurdumdakiyle aynı değil</b></summary>

<br>

Menülerin resmî bir kaynağı yok, herkese açık kaynaklardan derleniyor. Yurttan yurda ya da son dakikada değişebilir.

</details>

<details>
<summary><b>iPhone'da var mı?</b></summary>

<br>

Hayır, şimdilik yalnızca Android.

</details>

<a name="gizlilik"></a>

## 🔒 Uygulama nerelere bağlanıyor?

| Adres | Ne için |
| --- | --- |
| `wifi.gsb.gov.tr` | Giriş, çıkış, kota, geçmiş oturumlar. TC ve şifre **yalnızca** buraya gider |
| `gsbbizapi.gsb.gov.tr`, `giris.gsb.gov.tr` ve e-Devlet giriş sayfası | Yurt izni, sadece sen giriş yaparsan. e-Devlet şifreni resmî sayfaya yazarsın, uygulama görmez ve saklamaz. Oturum ve kaydettiğin yerler telefonunda şifreli durur; adres, telefon ve açıklama yalnızca izin isterken GSB'ye gider |
| `connectivitycheck.gstatic.com` | "İnternet var mı?" kontrolü |
| `speed.cloudflare.com` | Hız testi, sadece sen başlatınca |
| `github.com` ve GitHub'ın dosya adresleri | Yeni sürüm var mı diye bakmak, APK ve yemek menüsü indirmek |
| Yemek menüsü sitesi | Seçtiğin ilin bugünkü ve yarınki menü sayfaları, tüm seçenekleriyle. Üç saatte en fazla 4 sayfa. Seçtiğin il dışında hiçbir bilgi gitmez |

Konum, rehber, kamera, mikrofon ya da depolama izni **istemez**.

<a name="derleme"></a>

## 🛠️ Geliştiriciler için

<details>
<summary><b>Kaynaktan derleme</b></summary>

<br>

JDK 17 ve Android SDK (platform 36) gerekir.

```sh
export JAVA_HOME=/yol/jdk-17
export ANDROID_HOME=/yol/android-sdk
./gradlew :core:test :app:testDebugUnitTest :app:lintDebug
./gradlew :app:assembleDebug
```

İmzalı release için `app/keystore.properties.example` dosyasını `app/keystore.properties` olarak kopyalayıp doldur. Dosya yoksa `:app:assembleRelease` imzasız APK üretir.

Menü betiği (`scripts/fetch_menus.py`) kaynak adreslerini `MENU_SOURCE_1` ve `MENU_SOURCE_2` ortam değişkenlerinden okur (yerelde git'e girmeyen `scripts/sources.local`, GitHub Actions'ta repository secret). Uygulamayı derlemek için gerekmez.

Fork'ta `UpdateChecker.kt` içindeki `REPO` sabitini kendi deponla değiştir; yoksa güncelleyici buraya bakar.

</details>

<details>
<summary><b>Sürüm yayınlama</b></summary>

<br>

1. `app/build.gradle.kts` içinde `versionCode` ve `versionName` değerlerini artır.
2. `./gradlew :core:test :app:testDebugUnitTest :app:lintRelease`
3. `./gradlew :app:packageGithubRelease` → `app/build/dist/` içine `yurtnet-X.Y.Z.apk` ve `SHA256SUMS` yazar.
4. `vX.Y.Z` etiketiyle bir GitHub Release oluştur ve **iki dosyayı da** ekle. Draft ya da pre-release olmasın, güncelleyici onları görmez.
5. İmza anahtarı her sürümde aynı olmalı.

</details>

## 💬 Bir isteğin mi var?

Uygulamada olmasını istediğin bir şey, bir önerin ya da karşılaştığın bir sorun varsa **[GitHub profilimdeki](https://github.com/yYusufAk)** mail adresinden bana yazabilirsin.

## 📄 Lisans

[MIT](LICENSE)

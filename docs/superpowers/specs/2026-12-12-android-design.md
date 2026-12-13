# YurtNet — Android tasarım belgesi

Tarih: 2026-12-12 · Durum: taslak, onay bekliyor · "YurtNet" çalışma adıdır, değişebilir.

## 1. Amaç ve neden

KYK yurtlarındaki GSBWIFI ağı, oturumu ara ara kendiliğinden düşürüyor. Bu olunca internet sessizce kesiliyor ve kullanıcı ancak bir şeyler açılmayınca fark ediyor. Yeniden girmek için tarayıcıda wifi.gsb.gov.tr'yi açıp TC ve şifreyi yazmak gerekiyor. Kota bilgisi ve "Son Hareketler" sitede var, ama erişmesi zahmetli ve Son Hareketler okunması zor biçimde gösteriliyor.

YurtNet bu işleri arka planda wifi.gsb.gov.tr'ye karşı yapan, **anında açılan**, küçük bir Android uygulaması:

- Tek dokunuşla bağlanır ve oturumu kapatır.
- Oturum düşünce bunu fark edip kendiliğinden yeniden giriş yapar (isteğe bağlı).
- Kotayı ve son hareketleri temiz biçimde gösterir.
- Birden fazla hesabı (profil) cihazda saklar.

Hedef kitle yüz binlerce KYK öğrencisi. İlk kullanıcı projenin sahibi; amaç kısa sürede gerçekten kullanılabilen bir sürüm çıkarmak. Windows tepsi uygulaması daha sonra ayrı bir proje olarak yapılacak.

## 2. Hedefler (v1)

1. **Bağlan / Oturumu kapat:** Seçili profilin TC'si ve şifresiyle arka planda siteye giriş yapar; "Oturumu Sonlandır"ı da arka planda tetikler.
2. **Düşünce kendiliğinden bağlan:** Varsayılan olarak açık, ayarlardan kapatılabilir. Oturum düşünce bunu fark eder ve seçili profille yeniden giriş yapar. **Sahibin kararı (şimdilik):** Yalnızca kullanıcı uygulamayı GSBWIFI'dayken açtığında ya da Bağlan'a bastığında devreye girer. Ağ GSBWIFI'dan çıkınca kendini durdurur. Telefon yeniden başlatıldığında ya da uygulama hiç açılmadığında çalışmaz. Açılışta, yeniden başlatmada ya da her Wi-Fi değişiminde kendiliğinden başlama ileride eklenebilir. Çalıştığı sürece kalıcı bir bildirim gösterir: bağlı/bağlı değil durumu ve basit bağlantı kalitesi (gecikme). Düşmeyi yaklaşık 30 saniye içinde fark etmesi hedeflenir.
3. **Kota:** Sitedeki iki paket gösterilir: "Toplam" (genel, örn. 32768 MB) ve "Sosyal Medya" (örn. 5120 MB). Her biri için toplam, kalan, başlangıç ve bitiş tarihi, kalan süre. Ekranda "site kotayı 5 dakikada bir günceller" notu ve son güncellenme zamanı yer alır.
4. **Son Hareketler (temizlenmiş):** Siteden çekilir. İndirme ve yükleme ikisi de 0 olan satırlar varsayılan olarak gizlenir (gösterme seçeneği vardır); süreye bakılmaz. İstisna: listenin en yeni satırı süresi boşsa "açık oturum" olarak her zaman gösterilir. *(Claude'un kararı: açık oturum 0/0/boş görünebiliyor, ör. 10.12 09:18 satırı.)* Süre "2 sa 13 dk" gibi, veri "1,8 GB" gibi yazılır.
5. **Profiller:** Ekle, sil, seç. TC, şifre ve isteğe bağlı bir takma ad saklanır. Profil değiştirildiğinde önce açık oturum kapatılır, sonra yeni profille giriş yapılır.
6. **Hız testi:** Küçük ve sınırlı bir indirme/yükleme testi ile gecikme ölçümü. Kotadan yer ettiği için düğmenin yanında yaklaşık ne kadar harcayacağı yazar (örn. "~25 MB").
7. **Reklam engelleyici DNS (rehber):** Android, uygulamaların Özel DNS ayarını değiştirmesine izin vermez. Bu yüzden uygulama `dns.adguard-dns.com` adresini kopyalar ve kullanıcıyı ilgili ayar ekranına götürür. VPN tabanlı DNS filtresi yoktur.

8. **Otomatik güncelleme (sahibin kararı):** Uygulama günde en fazla bir kez, internet açıkken GitHub Releases'taki son sürümü kontrol eder. Yeni sürüm varsa APK'yı indirir, yayında verilen SHA-256 özetiyle doğrular ve Android'in paket yükleyicisiyle kurar.
   - Android'in izin verdiği sınır şu: ilk seferde kullanıcının "bu kaynaktan uygulama yükle" iznini vermesi ve kurulumu bir kez onaylaması gerekir. Android 12 ve üzerinde, uygulama kendi kurduğu güncellemeleri sonraki seferlerde onaysız kurabilir (`setRequireUserAction`). Eski sürümlerde her güncelleme tek dokunuşla onaylanır.
   - Android, imza anahtarı farklı bir APK'yı zaten reddeder.
   - Ayarlarda "otomatik güncelle" açılıp kapatılabilir, varsayılan olarak açıktır.

## 3. Kapsam dışı

- **Kota paylaşımı:** Sahibi tarafından "sonra bakarız" diye beklemeye alındı. Sitede kota devretme işlevi olup olmadığı bilinmiyor; yoksa bu özellik hesap paylaşımı demek.
- **Profil paylaşım linki:** Teknik olarak güvenli yapılamaz. Girişi yapan cihazın şifreyi bilmesi gerekir; link şifrelense bile anahtar uygulamanın içinde durur. v1'de yok.
- Duyurular, anketler, şifre değiştirme (en fazla siteye giden bir link olabilir).
- iOS ve Play Store. Dağıtım, GitHub Releases üzerinden imzalı APK ile yapılır.
- Windows uygulaması (ayrı proje). *Claude'un kararı:* Windows tarafı küçük bir Rust tepsi uygulaması olacağı için Kotlin kodu oraya taşınmaz; Kotlin Multiplatform kullanılmaz. Taşınacak olanlar protokol notları (`docs/portal-protocol.md`, Adım 0'da yazılır) ve temizlenmiş HTML test örnekleri. Android'de site istemcisi yine Android'den bağımsız ayrı bir modül olur (test kolaylığı için).
- Filtre aşma, tünel, proxy. Ağın kurallarına dokunulmaz.

## 4. Kesinlikle olmaması gerekenler

- **Resmi uygulama izlenimi vermek:** GSB veya KYK logosu kullanılmaz, uygulama adında "GSB" geçmez. Uygulamada açıkça "Resmi değildir, GSB/KYK ile bağlantısı yoktur" yazar. Renkler sitenin sıcak sarı/turuncu tonlarına yakın olabilir (bkz. 7), ama görsel kimlik kendine ait olmalı.
- **TC veya şifreyi wifi.gsb.gov.tr dışında bir yere göndermek:** Sunucu, analitik, çökme raporu servisi, reklam SDK'sı olmaz. İnternet izni yalnızca site, hız testi ve bağlantı kontrolü için kullanılır. Bunlara ek olarak GitHub, yalnızca güncelleme kontrolü için kullanılır (bkz. Hedef 8); bu isteklerle hiçbir kişisel veri gönderilmez.
- **Yavaş açılış:** Soğuk açılışta ana ekran (son bilinen durum ve kota önbellekten) Pixel 4a sınıfı orta seviye bir telefonda yaklaşık 500 ms içinde görünmeli. Ağ işleri ekranı bekletmez.
- **Siteyi yormak ve Son Hareketler'i kirletmek:** Gözlem şu: çerezsiz her yeni istek sitede yeni bir "giriş" kaydı açıyor gibi görünüyor (doğrulanacak, bkz. 8). Bu yüzden oturum çerezi (JSESSIONID ve BIGipServer… çerezleri) saklanır ve yeniden kullanılır. Kota en sık 5 dakikada bir çekilir. Ekran açılınca, önbellek 5 dakikadan eskiyse tek istek atılır.
- **Kullanıcının kendi VPN'ini bozmak:** Uygulama VPN kurmaz.

## 5. Kısıtlar ve bilinen gerçekler

Bilgiler 2026-12-10 tarihinde, GSBWIFI içinden yapılan gözleme dayanıyor.

- wifi.gsb.gov.tr **yalnızca GSBWIFI içinden** erişilebilir; dışarıdan bağlantı kurulamıyor.
- Sunucu `KYK Server`, arkasında F5 yük dengeleyici var (`BIGipServerpool_aps_portal` çerezi). Teknoloji JSF ve PrimeFaces 6.0 (sayfada sürüm 4.0.5). Formlar `/index.html`'e POST edilir ve her formda `javax.faces.ViewState` gizli alanı bulunur.
- **Oturum IP'ye bağlı:** Giriş yapılmış bir cihazdan gelen çerezsiz GET bile ana sayfayı (ad soyad, kota) döndürüyor. Giriş durumunu anlamanın en ucuz yolu bu olabilir: ana sayfa mı geliyor, giriş formu mu?
- **Gözlenen ana sayfa formları:** `mainPanel:kota` (kota akordeonu, içerik `mainPanel:kotaDisplay`) ve `servisUpdateForm`. Bu formdaki butonlar: Şifre Değiştirme `servisUpdateForm:j_idt124`, Son Hareketler Listesi `servisUpdateForm:j_idt125`, Oturumu Sonlandır `servisUpdateForm:j_idt127`. Ayrıca bir onay diyaloğu var (Yes `j_idt25`, No `j_idt26`). `j_idt…` kimlikleri JSF tarafından üretiliyor ve sürüm değişince kayabilir. Bu yüzden butonlar **kimlikle değil, metinle veya yapıyla** bulunmalı.
- Kota metni sayfa dili İngilizceyken şöyle: "Package Type: Social Media / Total Quota (MB): 5120.0 / Total Remaining Quota (MB) / Start Date / Expiration Date / Remaining Quota Time …" ve ikinci paket "Package Type: Total …". Sayfa Türkçe de gelebilir (`localeChangeForm`). İstemci dili sabitlemeli (`Accept-Language: tr`) ya da her iki dili ayrıştırabilmeli.
- **Son Hareketler:** PrimeFaces sayfalı tablo (10 satır, "1 of 5"). Sütunlar: Giriş Saati, Yurt Adı, İndirme(MB), Yükleme(MB), Süre(Sn), Servis. Aynı dakikada 0/0 değerli ikinci satırlar ve boş süreler görülüyor.
- **Android:** GSBWIFI'a bağlı ama giriş yapılmamışken Android ağı "internet yok" sayar ve varsayılan ağ olarak mobil veriyi kullanabilir. Bu yüzden tüm site istekleri **Wi-Fi ağına bağlanarak** gönderilir (`Network` nesnesinin soket fabrikası). Android'in kendi "Ağda oturum açın" bildirimi yine çıkabilir; ona dokunulmaz.
- **GSBWIFI'ın tanınması:** SSID okumak konum izni ve konumun açık olmasını gerektirir. Bu izin istenmez. Wi-Fi ağı üzerinden `wifi.gsb.gov.tr` erişilebiliyorsa o ağ GSB ağı sayılır.
- Arka planda çalışmak için Android 14+ ön plan servis türü kuralları ve Doze kısıtları geçerli. Hedef: minSdk 26, targetSdk 36.
- Geliştirme ortamı: taşınabilir JDK 17 ve Android SDK `C:\Users\akyus\claude\tools\` altında (PATH'te değil; `JAVA_HOME` derleme başına JDK 17'ye ayarlanmalı). Elde fiziksel test için yalnızca sahibin telefonu var. Site ancak yurt ağındayken test edilebilir.

## 6. Yaklaşımlar

| | Yaklaşım | Artısı | Eksisi |
|---|---|---|---|
| **A (seçildi)** | Yerel Kotlin ve Jetpack Compose. Site istemcisi saf Kotlin (Android bağımlılığı olmayan) ayrı bir modülde. | En hızlı açılış. Android ağ ve arka plan API'lerine doğrudan erişim. Site istemcisi ileride Windows'ta yeniden kullanılabilir. | Windows uygulaması ayrı bir iş. |
| B | Kotlin Multiplatform ve Compose Multiplatform (Android ve masaüstü tek kod). | Arayüz ve mantık ortak. | Windows tarafı JVM ile çalışır: 60-80 MB, yavaş açılış, "küçük tepsi uygulaması" hedefine ters. İlk günden fazla karmaşık. |
| C | Tauri v2 (sahibin Pofu'dan bildiği araç). | Tek kod, bilinen araç. | Android'de WebView yüzünden yaklaşık 1 sn açılış. Arka plan ağ servisi zahmetli. |

Flutter elendi: yeni bir araç öğrenmeyi gerektiriyor ve A'ya göre kazancı yok. **Sahip A'yı seçti.**

## 7. Sahibin verdiği kararlar

- Önce Android, sonra Windows.
- Kimlik bilgileri yalnızca kullanıcının kendi cihazında, şifreli olarak saklanır.
- Bağlan, oturumu kapat, kota, profil ekle/seç, hız testi ve DNS reklam engelleyici olacak. Duyurular ve anketler olmayacak.
- Son Hareketler'in hatalı/kötü gösterimi düzeltilmiş biçimde sunulacak.
- Kota paylaşımı beklemeye alındı.
- Renk paleti siteye yakın olacak: krem zemin (yaklaşık `#FFF0B3`), sarı butonlar (`#FFDC6E`), turuncu başlık degradesi (`#FF9F3A`→`#FFD27A`), koyu yeşil başlık yazısı (`#0B6B0B`). Kimlik kendine ait olacak (bkz. 4).
- Dağıtım GitHub APK ile. Sahibin Play geliştirici hesabı yok.
- "Düşünce kendiliğinden bağlan" olacak. Şimdilik yalnızca uygulama GSBWIFI'dayken açılınca devreye girecek (Hedef 2).
- Güncelleme kontrolü ve otomatik güncelleme olacak (Hedef 8).
- Son Hareketler'de gizleme kuralı ve Windows'a ne taşınacağı Claude'un kararı (Hedef 4, Bölüm 3).

## 8. Kod yazmadan önce yapılacak keşif (Adım 0)

Giriş sayfası henüz görülmedi. Plan bu adımla başlar ve sahibin GSBWIFI'da olmasını gerektirir:

1. Sahip tarayıcıda "Oturumu Sonlandır"a basar ve ardından normal şekilde giriş yapar. Bu sırada ağ trafiği kaydedilir (Chrome geliştirici araçları ya da Claude in Chrome). Şifreyi sahip yazar, kayıtta şifre maskelenir.
2. Öğrenilecekler: giriş formunun alanları, ViewState akışı, giriş sonrası yönlendirme, oturum kapatmanın onay diyaloğu ile tam isteği, Son Hareketler'in sayfalama isteği (PrimeFaces AJAX parçası mı, tam sayfa mı), hata mesajları (yanlış şifre, kota bitti, aynı anda cihaz sınırı varsa o).
3. "Çerezsiz istek yeni giriş kaydı açar mı?" sorusu test edilir: çerezi saklayarak ve saklamadan ikişer istek atılır, Son Hareketler karşılaştırılır.
4. Kişisel veriler (ad, TC, yurt) temizlenmiş HTML örnekleri test verisi olarak saklanır.

Adım 0'da CAPTCHA, SMS ya da cihaz sınırı gibi bir engel çıkarsa sahibe dönülür ve tasarım yeniden ele alınır.

## 9. Uygulayıcıya bırakılanlar

- Modül yapısı ve kütüphaneler: OkHttp ve Jsoup önerilir (bkz. 3, Windows notu), DataStore, WorkManager mı ön plan servis mi ve hangi servis türü.
- Şifreleme ayrıntısı. Gereksinim: anahtar Android Keystore'da (AES-GCM), veri uygulamanın özel deposunda ve yedeklemeden hariç tutulmuş (`allowBackup=false` / data extraction rules).
- Oturum düşmesini algılamanın ayrıntısı. Sinyal adayları: `generate_204` yoklamasının yönlendirilmesi, Android `NetworkCallback` doğrulama değişiklikleri, portal ana sayfasının gelmesi ya da gelmemesi. Kullanılacak olanlar Adım 0'dan sonra seçilir.
- Hız testi hedef sunucusu ve test boyutu.
- Ekran düzeni. Ana ekran; durum, büyük Bağlan/Kes düğmesi, iki kota kartı ve profil seçici içerir. Ayrı ekranlar: Son Hareketler, Profiller, Ayarlar (otomatik bağlan, DNS rehberi, hız testi, hakkında ve "resmi değildir" notu).
- Uygulama adı ve ikon önerisi (sahip onaylar).
- Test: site istemcisi, temizlenmiş HTML örnekleriyle birim testine tabi tutulur. Uçtan uca test sahibin telefonunda, yurt ağında yapılır.

## 10. Depo ve yayın

- Konum: `C:\Users\akyus\claude\yurtnet`, git deposu. Açık kaynak lisans (MIT önerisi). Kodun açık olması güvenin parçası.
- GitHub deposu açmak, push etmek ve sürüm (Release) yayımlamak için her seferinde sahibe sorulur.
- Release APK, sahibe ait bir imza anahtarıyla imzalanır. Anahtar depoya girmez; yedeklenmesi gerekir, kaybolursa güncellemeler kurulamaz.

## 11. Ek kapsam (sahibin 2026-12-13 gece kararları)

Sahip v1'e şunları ekledi. "Tüketim tahmini" ve "Hızlı Ayarlar kutucuğu" istenmedi.

1. **Kota uyarıları:** Genel kota %80 ve %95 dolunca, Sosyal Medya kotası bitince bildirim. Her eşik, her paket dönemi (paket türü + bitiş tarihi) için yalnızca bir kez gönderilir. Ayarlardan kapatılabilir.
2. **Ana ekran widget'ı:** Kalan kota (iki paket) ve Bağlan düğmesi. Veriyi önbellekten okur, kendi başına siteye istek atmaz; Bağlan'a basınca arka planda giriş yapılır.
3. **Karanlık tema:** Sistem temasını izler; ayarlardan Açık / Koyu / Sistem seçilebilir. Koyu tema sitenin sıcak tonlarını koruyan kendi paletidir.
4. **Bağlantı kalitesi geçmişi:** Bağlantı kontrolü her yapıldığında gecikme (ms) ve başarısızlık kaydedilir; 5 dakikalık dilimlerde özetlenir, son 7 gün tutulur. Ekranda son 24 saatin grafiği ve "en kötü saatler" özeti yer alır (yurt internetinin hangi saatlerde kötü olduğunu gösteren kanıt). Kayıtlar yalnızca telefonda kalır.
5. **Uygulama kapalıyken de otomatik bağlan** (Hedef 2'deki "şimdilik b" kararını genişletir; **sahip sabah gözden geçirecek**): Ayar "Uygulama kapalıyken de bağlan", varsayılan açık. Telefon açılınca ve uygulama ilk açıldığında Wi-Fi ağ geri çağrısı (PendingIntent ile) kaydedilir. Telefon bir Wi-Fi'a bağlanınca kısa bir arka plan işi GSB ağı mı diye bakar, giriş gerekiyorsa seçili profille giriş yapar ve mümkünse oturum takibi için ön plan servisini başlatır. Android arka plandan servis başlatmaya izin vermezse 15 dakikalık periyodik kontrol ile yetinilir. Xiaomi/HyperOS gibi sistemler için "otomatik başlatma" izni rehberi gösterilir. Yanlış şifre kilidi (Hedef 2) burada da geçerlidir ve kalıcıdır.
6. **İngilizce arayüz:** Tüm metinler kaynak dosyalarında; Türkçe varsayılan, İngilizce çeviri. Android 13+ uygulama dili ayarı desteklenir. Siteye giden istekler yine `Accept-Language: tr` ile gider.
7. **Siteye kısayollar:** "Şifremi unuttum" ve "Şifre değiştir" için siteye ya da e-Devlet'e giden linkler (tarayıcıda açılır; uygulama bu sayfalarda işlem yapmaz).
8. **Yurt yemek menüsü:** KYK yurtlarının günlük kahvaltı ve akşam yemeği menüsü. Bugün açılır; önceki/sonraki günlere geçilir, ay görünümü vardır. Kaynak araştırması: `.superpowers/sdd/…/research-menu-and-name.md`. Menü verisi kişisel veri içermez.
9. **Uygulama adı:** "YurtNet" çalışma adıdır; çakışma araştırması yapılır, sahibe seçenek sunulur. Ad tek bir kaynak dizgisinde (`app_name`) tutulur ki değiştirmek ucuz olsun; `applicationId` değişmez.

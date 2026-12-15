# wifi.gsb.gov.tr protokol notları

2026-12-13'te GSBWIFI içinden, telefon Chrome'u üzerinden (CDP) kaydedildi. Sunucu "KYK Server", JSF + PrimeFaces 6.0, Spring Security. Örnekler: `core/src/test/resources/fixtures/` (ad, TC ve yurt adı `AD SOYAD` / `ÖRNEK YURDU` ile değiştirildi). Bu belge Windows sürümü için de referanstır.

## Genel

- Yalnızca GSBWIFI içinden erişilebilir. Taban adres `https://wifi.gsb.gov.tr/`.
- Oturum IP'ye bağlı: giriş yapılmış bir cihazdan çerezsiz GET bile ana sayfayı döndürür.
- Dil: `Accept-Language: tr-TR,tr` gönderilince sayfa Türkçe gelir. Etiketlerin İngilizcesi de aşağıda (EN örneği `home_en.html`).
- CAPTCHA yok (head'de `captcha.js` yükleniyor ama formda kullanılmıyor, `validateForm()` `true` döner).
- Çerezler: `JSESSIONID` (HttpOnly) ve `BIGipServerpool_aps_portal`. Yalnızca `BIGipServer*` saklanır; `JSESSIONID` her işlemde tazedir (bkz. "Her işlem yeni oturumla").

## Durum (state)

`GET /` →
- **Giriş yapılmış:** 200, ana sayfa (`home_tr.html`). İşaret: `#mainPanel\:kotaDisplay` öğesi var. Ad soyad `span.myinfo` (ilk), "Son Giriş", "Konum" `label.myinfo`.
- **Giriş gerekli:** giriş sayfası (`login_page.html`). İşaret: `form[action=/j_spring_security_check]` var.
- İkisi de yoksa: `Unknown`.

### Kota metni (`#mainPanel\:kotaDisplay`)

Paketler "Paket Tipi:" / "Package Type:" etiketiyle başlar. Her pakette etiket → değer çiftleri (`label` öğeleri sırayla):

| TR | EN | Örnek değer |
|---|---|---|
| Paket Tipi | Package Type | `Sosyal Medya` / `Social Media`, `Toplam` / `Total` |
| Toplam Kota (MB) | Total Quota (MB) | `5120.0` |
| Toplam Kalan Kota (MB) | Total Remaining Quota (MB) | `32333.23` |
| Başlangıç Tarihi | Start Date | `01.12.2026` |
| Sona Erme Tarihi | Expiration Date | `31.12.2026` |
| Kalan Kota Zamanı | Remaining Quota Time | `18 gn 23 sa 45 dk 25 sn` / `21 Day 14 h 34 m 18 s` |

Paketlerden önce oturum bilgisi var: "Oturum Süresi" / "Session Time" ve "Login Zamanı" / "Login Time" (`13/12/2026 00:14:34`). Bilgi notu: "Kota bilgileri 5 dk aralıklarla güncellenmektedir."

## Giriş (login)

`POST /j_spring_security_check`, `application/x-www-form-urlencoded`, ViewState gerekmez:

```
j_username=<TC>&j_password=<şifre>&submit=Giriş
```

- **Başarılı:** `302 Location: https://wifi.gsb.gov.tr/` → ana sayfa.
- **Yanlış şifre:** `302 Location: https://wifi.gsb.gov.tr/login.html?error=true` → giriş sayfası; mesaj kırmızı `span.myinfo` içinde: `Kullanıcı Adı/Şifre yanlış.` (`login_wrong_password.html`).
- `error=true` ile gelen başka mesajlar (kota bitti vb.; cihaz sınırı ayrı bir sayfadır, aşağıya bakın) görülmedi; metin "Kullanıcı Adı/Şifre yanlış" içermiyorsa `Rejected(mesaj)` sayılır.
- Yönlendirmeyi el ile izlemek gerekmez; OkHttp'nin izlediği son URL'ye ve sayfaya bakılır.

## Çıkış (logout)

Tarayıcı akışı: ana sayfada "Oturumu Sonlandır" butonu bir PrimeFaces AJAX POST'u yapar, ardından tarayıcı `GET /logout` → `302 /cikisSon.html?logout=1` ("Çıkış yapılıyor. Lütfen bekleyiniz.", `logout_done.html`) → `GET /login.html?logout=1`.

İstemci tarayıcı akışını izler: önce ana sayfadaki "Oturumu Sonlandır" / "End Session" butonuyla AJAX POST (aşağıdaki biçim), sonra `GET /logout` ve yönlendirmeler. Son URL `logout=1` içeriyorsa ya da ardından gelen `state()` `LoginRequired` ise başarılı. (`GET /logout`'un tek başına yetip yetmediği Task 14'te telefonda denenecek.)

## PrimeFaces AJAX buton isteği (Son Hareketler, çıkış)

`POST /index.html`, başlıklar `Faces-Request: partial/ajax`, `X-Requested-With: XMLHttpRequest`, gövde:

```
javax.faces.partial.ajax=true
javax.faces.source=<butonId>
javax.faces.partial.execute=@all
<butonId>=<butonId>
servisUpdateForm=servisUpdateForm
javax.faces.ViewState=<ana sayfadaki ViewState>
```

Buton kimlikleri (`servisUpdateForm:j_idt125` vb.) üretilmiş kimliklerdir; buton `#servisUpdateForm button` içinde **metniyle** bulunur:

| İşlem | TR | EN |
|---|---|---|
| Son Hareketler | Son Hareketler Listesi | Last Actions List |
| Çıkış | Oturumu Sonlandır | End Session |
| Şifre değiştir | Şifre Değiştirme | Change Password |

Yanıt `text/xml` partial-response; `<update id="javax.faces.ViewRoot"><![CDATA[ ...tam sayfa... ]]>`. CDATA içindeki HTML ayrıştırılır.

## Son Hareketler

Yukarıdaki AJAX isteği "Son Hareketler Listesi" butonuyla yapılır; yanıtın içindeki sayfa `sonHareketler.html` (`activities_p1.xml`).

- Tablo `#sorguSonuclari`; başlıklar: `Giriş Saati`, `Yurt Adı`, `İndirme(MB)`, `Yükleme(MB)`, `Süre(Sn)`, `Servis`. Satırlar `tbody#sorguSonuclari_data tr`.
- Giriş saati biçimi `dd.MM.yyyy HH:mm:ss`. Süre boş olabilir (açık ya da kapanmamış oturum).
- **Sayfalama sunucu tarafında (2026-12-15 canlı doğrulandı):** ilk yanıt 10 satır + `rowCount:<toplam>` ve "(1 of N)" verir (örnek: 92 kayıt, 10 sayfa; 2026-12-11'deki "1 of 1" yalnızca o gün 10 kayıt olduğu içindi). Sonraki sayfa PrimeFaces paginator isteğiyle alınır, aynı web oturumunda ve ilk yanıttaki ViewState ile: `POST /sonHareketler.html`, `Faces-Request: partial/ajax`, gövde `javax.faces.partial.ajax=true`, `javax.faces.source=sorguSonuclari`, `javax.faces.partial.execute=sorguSonuclari`, `javax.faces.partial.render=sorguSonuclari`, `sorguSonuclari=sorguSonuclari`, `sorguSonuclari_pagination=true`, `sorguSonuclari_first=<10*sayfa>`, `sorguSonuclari_rows=10`, `sorguSonuclari_encodeFeature=true`, `<form>=<form>`, `javax.faces.ViewState`. Tablo hiçbir `<form>` içinde değildir; PrimeFaces gibi sayfadaki ilk form (`localeChangeForm`) kullanılır. Yanıt `<update id="sorguSonuclari">` içinde yalnızca `<tr>` satırlarıdır (başlık yok; sütun sırası ilk sayfayla aynı). Sayfa başına seçenekler 10/15/20.
- Aynı dakikada 0/0/0 ya da 0/0/boş "eş" satırlar sitenin kendi verisinde var (bizim isteklerimizden bağımsız).
- Geri dönüş: "Ana Sayfa" butonu `userUpdateForm` üzerinden AJAX POST `/sonHareketler.html`; istemcinin buna ihtiyacı yok.

## Cihaz sınırı (maksimumCihazHakkiDolu)

Hesap aynı anda tek cihazla açılabilir. Başka bir cihaz (ör. PC) oturumu tutarken telefonun girişi şöyle sonuçlanır (2026-12-13, telefon günlüğü):

```
POST /j_spring_security_check  -> 302 Location: https://wifi.gsb.gov.tr/
GET  /                         -> 302 Location: https://wifi.gsb.gov.tr/maksimumCihazHakkiDolu.html
GET  /maksimumCihazHakkiDolu.html -> 200
```

**Oturum sahipliği (önemli):** cihaz sınırı sayfası, girişi gönderen POST'un oluşturduğu **web oturumuna (JSESSIONID)** aittir. Giriş yapmamış bir cihazın çerezsiz yeni bir oturumda yaptığı `GET /` sınır sayfasını değil giriş sayfasını (`302 /login.html`) görür (çıkış yapılmış cihazda bu canlıda görüldü; hesabın başka cihazda açık olduğu durumda aynı şeyin geçerli olması ise bir ÇIKARIMDIR, canlıda ayrıca doğrulanmadı). Giriş yapılmış bir cihazın çerezsiz `GET /`'i ana sayfayı görür. Bu yüzden sınır yalnızca bir **giriş sonucundan** öğrenilir (`LoginResult.DeviceLimit`); `state()` hiçbir zaman "cihaz sınırı" döndürmez (bu sayfayı gören oturum "giriş yok" sayılır). Eski çerezle görülen "uygulama açılışında da aynı sayfaya yönleniyor" gözlemi, saklanan zehirli JSESSIONID'den kaynaklanıyordu. Örnek sayfa: `device_limit.html` (MAC `02-00-00-00-00-01` olarak değiştirildi).

- **Tanıma:** son URL yolu `maksimumCihazHakkiDolu` içeriyorsa ya da sayfa yapısı uyuyorsa (tablo satırları + `data-pfconfirmcommand` düğmesi). İstemci: `LoginResult.DeviceLimit(sessions)`; şifre sorunu değildir, profil kilitlenmez.
- **İleti:** `.ui-message-error-detail`: "Giriş Başarısız: Maksimum giriş sayısına ulaştınız. Aynı anda birden fazla cihazla giriş yapılamamaktadır. Bir önceki oturumunuzu kapatmanız gerekmektedir."
- **Oturum tablosu:** PrimeFaces datatable (`Başlangıç Zamanı`, `Mac`, `İşlem`); her açık oturum için bir satır. Başlangıç `dd-MM-yyyy HH:mm:ss`, MAC `02-00-00-00-00-01` biçimi. İstemci ham metni saklar; MAC karşılaştırması ayraçsız ve büyük/küçük harfsiz yapılır.
- **Satır formu:** her satırda kendi formu (`j_idt20:0:j_idt26`, action `/maksimumCihazHakkiDolu.html`) ve "Sonlandır" düğmesi. Kimlikler üretilmiştir; satırlar yapıyla, düğme `data-pfconfirmcommand` özniteliğiyle bulunur. Onay penceresi yalnızca istemci tarafıdır; Tamam, `PrimeFaces.ab({s:"<düğme>",u:"<satır formu>"})` çağırır.
- Sayfada ayrıca "Yenile", "Çıkış" (`/logout`) ve "Sık Sorulan Sorular" düğmeleri var.

### Onaylı devralma (`PortalApi.takeOver`) — tek işlem, tek oturum

1. Giriş POST'u; sonuç sınır sayfasıysa (aynı web oturumunda) satırlar okunur.
2. Cihazı yeni bir oturumda `GET /` ile bakarsak zaten girişli çıkarsa (girişli cihazın ikinci girişi de sınır sayfasına düşer) iş biter: `Success`.
3. Kullanıcının onayladığı **MAC**'e uyan satırın "Sonlandır" düğmesi **aynı oturumda** (aynı ViewState) AJAX ile gönderilir; satır listede yoksa hiçbir şey sonlandırılmaz ve liste değişti sonucu döner.
4. Gövde `PrimeFaces.ab` çağrısından çıkarılmıştır (canlıda çalıştığı görüldü, tam yanıt biçimi DOĞRULANMADI):

   `POST <satır formunun action'ı>` (aynı köken şart), başlıklar `Faces-Request: partial/ajax`, `X-Requested-With: XMLHttpRequest`, gövde:

   ```
   javax.faces.partial.ajax=true
   javax.faces.source=<düğme>
   javax.faces.partial.execute=@all
   javax.faces.partial.render=<satır formu>
   <düğme>=<düğme>
   <satır formu>=<satır formu>
   javax.faces.ViewState=<sayfadaki ViewState>
   ```
5. Yanıt yalnızca tanınır bir başarıysa (HTTP 2xx ve `<partial-response>`, `<error>`/ViewExpired/Exception işareti yok; ya da giriş sayfasına yönlendirme) sonlandırma sayılır. Aksi halde "kapatılamadı" ve **hiç giriş denenmez**.
6. Oturum gecikmeyle kapanır: giriş 2, 5, 10, 20 ve 30. saniyelerde (kümülatif) yeni oturumlarda yeniden denenir; sınır sayfası ya da bir bağlantı hatası yeniden denenir, başka sonuç durdurur.

Bu yalnızca kullanıcı açıkça onayladığında yapılır (Home'daki "O oturumu kapat ve bağlan" + onay penceresindeki MAC); servis, worker ve widget hiçbir zaman başka oturumu sonlandırmaz.

### Çıkış ve cihaz sınırı

Bu cihazın oturumu yoksa (`state()` = `LoginRequired`) çıkış zaten yapılmış sayılır, `logout()` `true` döner.

## Her işlem yeni oturumla (taze JSESSIONID)

Telefonda görüldü (2026-12-13): portalın gerçek durumu **IP'ye bağlıdır**, çereze değil; saklanan `JSESSIONID` her iki yönde de yanıltır:

- Giriş `maksimumCihazHakkiDolu` sayfasına düşünce çerez "zehirli" kalır: çerezli her `GET /` o sayfaya yönlenir, çerezsiz `GET /` ise giriş yapılmış ana sayfayı (200, `kotaDisplay`) döndürür.
- Portal oturumu başka yerden kapatılınca (ör. ayrı web oturumunda "Oturumu Sonlandır" + `/logout`) çerezsiz `GET /` → `302 /login.html` (gerçek: çıkış yapılmış, internet yok), ama eski çerezli `GET /` hâlâ 200 ana sayfayı verir. İstemci "bağlısın" sanıp otomatik yeniden girişi hiç denemez.

Karar (plandaki "çerezler saklanıp yeniden gönderilir" kuralını geçersiz kılar): `PortalClient`in her üst düzey işlemi (`state`, `login`, `logout`, `activities`, `takeOver`) **taze bir JSESSIONID ile** başlar. JSESSIONID hiç saklanmaz ve sonraki işleme gönderilmez; `BIGipServer*` (yük dengeleyici) çerezleri saklanıp gönderilmeye devam eder. Tek bir işlemin içinde çerezler normal akar (ViewState POST'ları oturumlarını ister). Ayrıca `login()` cihaz sınırı sayfasında biterse (zaten girişli bir cihazın ikinci girişi de oraya düşer) yeni bir web oturumunda `GET /` yapılır; giriş yapılmış ana sayfaysa giriş geçerlidir (`Success`), değilse gerçek cihaz sınırıdır.

Bağlanmadan önce `state()` okunur: zaten girişliyse `j_spring_security_check` gönderilmez (ikinci giriş cihaz sınırı yaratır). Listelenen oturum bu telefonun kendi eski oturumu da olabilir (MAC eşleşti).

## Bilinmeyenler

- Sonlandırma isteğinin tam yanıt biçimi (partial-response içeriği) kaydedilmedi; kaç saniyede etkili olduğu da bilinmiyor.
- Kota bitince giriş davranışı.
- Cihaz sınırı yanıtlarının (tekrarlı giriş POST'ları) portalda bir kısıtlama ya da kilit sayacına işleyip işlemediği.

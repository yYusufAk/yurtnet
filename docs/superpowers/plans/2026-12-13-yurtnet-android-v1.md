# YurtNet Android v1 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** wifi.gsb.gov.tr'ye arka planda giriş/çıkış yapan, kota ve temiz Son Hareketler gösteren, düşünce yeniden bağlanan, anında açılan Android uygulaması.

**Architecture:** İki Gradle modülü. `core` saf Kotlin/JVM: portal istemcisi (OkHttp + Jsoup), ayrıştırıcılar, saf karar mantığı (yeniden bağlanma politikası, sürüm karşılaştırma, biçimlendirme). Bilgisayarda JUnit ile test edilir. `app` Android: Compose arayüzü, Keystore ile şifreli profil deposu, Wi-Fi ağına bağlı HTTP istemcisi, ön plan servisi, güncelleyici. Bağımlılıklar elle kurulan tek bir `AppContainer` ile verilir (Hilt yok; açılışı yavaşlatmasın diye).

**Tech Stack:** Gradle 8.11.1, AGP 8.9.1, Kotlin 2.1.0, Compose BOM 2024.12.01, OkHttp 4.12.0 (+ mockwebserver), Jsoup 1.18.3, kotlinx-coroutines 1.9.0, DataStore Preferences 1.1.1, JUnit 4.13.2. Sürümler Dolphy-App ile aynı tutuldu, böylece yerel önbellek kullanılıyor.

**Spec:** `docs/superpowers/specs/2026-12-12-android-design.md`

## Global Constraints

- applicationId `io.github.yyusufak.yurtnet`, minSdk 26, targetSdk 36, compileSdk 36.
- Kaynak paketleri: `io.github.yyusufak.yurtnet.core` (core), `io.github.yyusufak.yurtnet` (app).
- Derleme ortamı: `JAVA_HOME=C:\Users\akyus\claude\tools\jdk\jdk-17.0.21.1+2`, `ANDROID_HOME=C:\Users\akyus\claude\tools\android-sdk`. Her derleme komutunda bunlar ayarlanır.
- TC ve şifre yalnızca `https://wifi.gsb.gov.tr/` adresine gönderilir. Analitik, çökme raporu ve reklam SDK'sı yoktur. Diğer ağ hedefleri şunlarla sınırlı: `connectivitycheck.gstatic.com` (yoklama), `speed.cloudflare.com` (hız testi), `api.github.com` ve `github.com` (güncelleme), `raw.githubusercontent.com` (yalnızca yemek menüsü JSON'u, Task 20).
- Uygulama adında ve görsellerde "GSB" ve KYK logosu yoktur. Hakkında ekranında ve ilk açılışta şu metin yer alır: **"Resmi değildir. GSB/KYK ile bağlantısı yoktur."**
- Renkler: zemin `#FFF0B3`, buton `#FFDC6E`, başlık degradesi `#FF9F3A`→`#FFD27A`, başlık yazısı `#0B6B0B`.
- Kota en sık 5 dakikada bir çekilir. Portal çerezleri (JSESSIONID, BIGipServer…) saklanır ve yeniden kullanılır.
- Portal istekleri yalnızca Wi-Fi `Network` üzerinden yapılır, mobil veriye asla düşmez.
- Konum izni istenmez. VPN kurulmaz. `allowBackup=false`.
- Arayüz dili Türkçe.
- Soğuk açılışta ana ekran ağ beklemeden önbellekten çizilir. Hedef `am start -W` TotalTime ≤ 500 ms.
- GitHub deposu açmak, push etmek ve Release yayınlamak sahibin onayına bağlıdır. Güncelleme kaynağı sabiti `yYusufAk/yurtnet`.

## Review Focus

1. **Yanlış şifre ile oto-bağlanma döngüsü:** Hesabı kilitletebilir. Beklenen: `WrongCredentials` sonrası oto-bağlanma durur, kullanıcıya bildirilir. → Task 5'teki test.
2. **Site HTML'i değişince:** Beklenen: çökmez, `PortalState.Unknown` döner, ekranda "Site değişmiş olabilir, güncellemeyi kontrol et" yazar. → Task 2'deki test.
3. **GSBWIFI'da değilken ya da Wi-Fi kapalıyken Bağlan'a basmak:** Beklenen: "GSBWIFI'a bağlı değilsin" mesajı, mobil veriden istek gitmez. → Task 8'deki test.
4. **Yavaş veya donan portal (yurt Wi-Fi'ında 1 sn'lik sıçramalar):** Beklenen: bağlanma 5 sn, okuma 10 sn zaman aşımı; `LoginResult.Error` döner, arayüz donmaz. → Task 4'teki test.
5. **Profil değiştirirken çıkışın başarısız olması:** Beklenen: yeni profille giriş denenmez, hata gösterilir. → Task 9'daki test.

---

### Task 0: Portal keşfi — TAMAMLANDI (2026-12-13, controller)

Sonuç: `docs/portal-protocol.md` ve `core/src/test/resources/fixtures/{home_tr.html, home_en.html, login_page.html, login_wrong_password.html, activities_p1.xml, logout_done.html}`. CAPTCHA yok. Aşağıdaki adımlar tarihsel kayıttır; Task 2-4 gerçek bulgulara göre güncellendi.

**Files:**
- Create: `docs/portal-protocol.md`
- Create: `core/src/test/resources/fixtures/{home_en.html, home_tr.html, login_page.html, login_wrong_password.html, activities_p1.html, activities_p2.html}`

- [ ] **Step 1:** Mevcut ana sayfayı `Accept-Language: tr` ve `en` ile çerezsiz GET'le kaydet (`home_tr.html`, `home_en.html`).
- [ ] **Step 2:** Sahip, Claude in Chrome ile açılan sekmede "Oturumu Sonlandır"a basar. Çıkış isteği (form alanları, onay diyaloğu, PrimeFaces AJAX başlıkları) ağ kaydından yazılır. Ardından giriş sayfası kaydedilir (`login_page.html`).
- [ ] **Step 3:** Sahip önce bilerek yanlış şifreyle giriş dener (`login_wrong_password.html` kaydedilir), sonra doğru şifreyle girer. Giriş POST'unun alan adları, ViewState akışı ve yönlendirmesi kaydedilir. Şifre kayıtta `***` olarak maskelenir.
- [ ] **Step 4:** Son Hareketler listesini aç, 2. sayfaya geç, iki yanıtı kaydet. Sayfalama isteğinin tam sayfa mı AJAX parçası mı olduğunu not et.
- [ ] **Step 5:** Çerez testi: çerez saklanarak 2 GET, saklanmadan 2 GET at. Son Hareketler'e yeni satır düşüp düşmediğini karşılaştır ve sonucu yaz.
- [ ] **Step 6:** Tüm örneklerde ad soyad, TC ve yurt adını sahte değerlerle değiştir. Sahte değerler: `AD SOYAD`, `12345678901`, `ÖRNEK YURDU`. `grep -ri "<sahibin soyadı>" fixtures/` boş dönmeli.
- [ ] **Step 7:** `docs/portal-protocol.md` dosyasına her işlemi yaz: login, logout, state, activities(page). Her biri için URL, method, form alanları, butonun hangi metin veya yapıyla bulunacağı, başarı ve hata göstergeleri.
- [ ] **Step 8 (karar noktası):** CAPTCHA, SMS ya da cihaz sınırı görüldüyse planı burada durdur ve sahibe dön.
- [ ] **Step 9:** `git init`, sonra `git add docs core/src/test/resources`, commit `docs: portal protocol and redacted fixtures`.

### Task 1: Proje iskeleti ve biçimlendirme yardımcıları

**Files:**
- Create: `settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`, `gradle.properties`, `.gitignore` (`local.properties`, `keystore.properties`, `*.jks`, `build/`)
- Create: Gradle wrapper (Dolphy-App'teki `gradlew`, `gradlew.bat`, `gradle/wrapper/*` kopyalanır, 8.11.1)
- Create: `core/build.gradle.kts` (kotlin("jvm"), jvmToolchain 17)
- Create: `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `app/src/main/kotlin/io/github/yyusufak/yurtnet/MainActivity.kt` (boş Compose "YurtNet" yazısı)
- Create: `core/src/main/kotlin/io/github/yyusufak/yurtnet/core/Format.kt`
- Test: `core/src/test/kotlin/.../core/FormatTest.kt`

**Interfaces:**
- Produces: `fun formatDuration(seconds: Long): String`, `fun formatMegabytes(mb: Double): String`

- [ ] **Step 1: Failing test**
```kotlin
@Test fun duration() {
  assertEquals("2 sa 13 dk", formatDuration(7980))
  assertEquals("45 sn", formatDuration(45))
  assertEquals("9 sa 28 dk", formatDuration(34080))
  assertEquals("1 gün 2 sa", formatDuration(93600))
}
@Test fun megabytes() {
  assertEquals("422 MB", formatMegabytes(422.0))
  assertEquals("1,8 GB", formatMegabytes(1871.0))
  assertEquals("23,7 GB", formatMegabytes(24280.82))
}
```
- [ ] **Step 2:** `gradlew.bat :core:test` → FAIL (unresolved reference).
- [ ] **Step 3:** `Format.kt`. Kurallar: 1024 MB = 1 GB, bir ondalık, virgül ayırıcı. Süre en büyük iki birimle yazılır, sıfır birim atlanır.
- [ ] **Step 4:** `gradlew.bat :core:test` → PASS. `gradlew.bat :app:assembleDebug` → BUILD SUCCESSFUL.
- [ ] **Step 5:** Commit `build: scaffold core and app modules`.

### Task 2: Ana sayfa ayrıştırıcı (giriş durumu ve kota)

**Files:**
- Create: `core/src/main/kotlin/.../core/Models.kt`, `core/src/main/kotlin/.../core/HomePageParser.kt`
- Test: `core/src/test/kotlin/.../core/HomePageParserTest.kt`

**Interfaces:**
- Produces:
```kotlin
enum class PackageType { TOTAL, SOCIAL_MEDIA }
data class QuotaPackage(val type: PackageType, val totalMb: Double, val remainingMb: Double,
  val start: LocalDate, val end: LocalDate, val remainingTimeSec: Long)
sealed interface PortalState {
  data class LoggedIn(val fullName: String, val quotas: List<QuotaPackage>) : PortalState
  data object LoginRequired : PortalState
  data class Unknown(val reason: String) : PortalState
}
object HomePageParser { fun parse(html: String): PortalState }
```

- [ ] **Step 1: Failing tests**
  - `parsesTurkishQuota`: `home_tr.html` → LoggedIn(fullName="AD SOYAD"). SOCIAL_MEDIA: total 5120.0, remaining 5120.0. TOTAL: total 32768.0, remaining 32333.23. Her ikisinde start 2026-12-01, end 2026-12-31, remainingTimeSec 1640725 ("18 gn 23 sa 45 dk 25 sn").
  - `parsesEnglishQuota`: `home_en.html` → SOCIAL_MEDIA: total 5120.0, remaining 5119.63. TOTAL: total 32768.0, remaining 24280.82. remainingTimeSec 1866858 ("21 Day 14 h 34 m 18 s"), end 2026-12-31.
  - `loginPageIsLoginRequired`: `login_page.html` → `LoginRequired`.
  - `garbageIsUnknown`: `"<html><body>bakım</body></html>"` → `Unknown`; ayrıca kota başlığı var ama sayı yok → `Unknown`, exception atılmaz.
- [ ] **Step 2:** `gradlew.bat :core:test --tests "*HomePageParserTest"` → FAIL.
- [ ] **Step 3:** `docs/portal-protocol.md` dosyasının "Durum (state)" ve "Kota metni" bölümlerini oku. Jsoup ile `mainPanel:kotaDisplay` öğesini bul, paketleri "Paket Tipi:/Package Type:" etiketlerine göre böl, alanları TR/EN etiket tablosuyla oku (sayfa düzgün UTF-8). Tarih `dd.MM.yyyy`; süre `(\d+) (gn|Day) (\d+) (sa|h) (\d+) (dk|m) (\d+) (sn|s)`. `form[action*=j_spring_security_check]` varsa LoginRequired; ikisi de yoksa ya da bir alan okunamazsa Unknown.
- [ ] **Step 4:** Testler PASS.
- [ ] **Step 5:** Commit `core: parse portal home page and quota`.

### Task 3: Son Hareketler ayrıştırıcı ve süzgeç

**Files:**
- Create: `core/src/main/kotlin/.../core/ActivityParser.kt`, `core/src/main/kotlin/.../core/ActivityFilter.kt`
- Test: `core/src/test/kotlin/.../core/ActivityTest.kt`

**Interfaces:**
- Produces:
```kotlin
data class ActivityRow(val loginTime: LocalDateTime, val dorm: String,
  val downloadMb: Long, val uploadMb: Long, val durationSec: Long?) // boş süre = null
data class ActivityPage(val rows: List<ActivityRow>, val page: Int, val pageCount: Int)
object ActivityParser { fun parse(html: String): ActivityPage }
fun visibleActivities(rows: List<ActivityRow>, showEmpty: Boolean): List<ActivityRow>
```

- [ ] **Step 1: Failing tests**
  - `parsesPartialResponse`: `activities_p1.xml` (PrimeFaces partial-response; CDATA içindeki HTML) → 10 satır, `page=1, pageCount=1`, dorm `ÖRNEK YURDU`. İlk satır `11.12.2026 20:01:00`, 0/0/null. Bilinen satır: `11.12.2026 04:52:00` için `downloadMb=365, uploadMb=919, durationSec=32723`. Ayrıca düz HTML (CDATA'sız) girdi de kabul edilir.
  - `hidesZeroRowsButKeepsOpenSession`: girdi [09:18 0/0/null (en yeni), 07:49 1871/111/34080, 07:49 0/0/0, 15:30 0/0/null] → `showEmpty=false` ile [09:18, 07:49(1871)].
  - `showEmptyKeepsAll`: aynı girdi, `showEmpty=true` → 4 satır.
- [ ] **Step 2:** FAIL.
- [ ] **Step 3:** Kural (spec Hedef 4): indirme ve yükleme ikisi de 0 olan satırlar gizlenir. İstisna: listenin en yeni satırı ve süresi null ise gizlenmez. Sütun eşlemesi başlık metniyle yapılır, sıraya güvenilmez.
- [ ] **Step 4:** PASS. **Step 5:** Commit `core: parse and filter recent activity`.

### Task 4: Portal istemcisi (login, logout, durum, hareketler)

**Files:**
- Create: `core/src/main/kotlin/.../core/JsfForm.kt`, `core/src/main/kotlin/.../core/PortalClient.kt`, `core/src/main/kotlin/.../core/CookieStore.kt`
- Test: `core/src/test/kotlin/.../core/PortalClientTest.kt` (MockWebServer, Task 0 örneklerini yanıt olarak verir)

**Interfaces:**
- Consumes: `HomePageParser`, `ActivityParser` (Task 2-3)
- Produces:
```kotlin
sealed interface LoginResult {
  data object Success : LoginResult
  data class WrongCredentials(val message: String) : LoginResult
  data class Rejected(val message: String) : LoginResult   // kota bitti, cihaz sınırı vb.
  data class Error(val cause: Throwable) : LoginResult
}
interface PortalApi {
  suspend fun state(): PortalState
  suspend fun login(tc: String, password: String): LoginResult
  suspend fun logout(): Boolean
  suspend fun activities(): ActivityPage   // site yalnızca son 10 kaydı verir
}
interface CookieStore { fun load(): List<Cookie>; fun save(cookies: List<Cookie>) }
class PortalClient(client: OkHttpClient, cookies: CookieStore,
  baseUrl: HttpUrl = "https://wifi.gsb.gov.tr/".toHttpUrl()) : PortalApi
```

- [ ] **Step 1: Failing tests**
  - `loginPostsSpringForm`: `POST /j_spring_security_check` isteği, gövdesi `j_username=12345678901&j_password=pw&submit=Giri%C5%9F` olacak şekilde gider. Sunucu `302 Location: /` ve ardından `home_tr.html` döner → `Success`. Tüm istekler `baseUrl` ana makinesine gider.
  - `wrongPassword`: `302 Location: /login.html?error=true` ve ardından `login_wrong_password.html` → `WrongCredentials("Kullanıcı Adı/Şifre yanlış.")`.
  - `logoutClicksEndSessionByText`: Önce `GET /` (`home_tr.html`). Ardından `POST /index.html` gider; başlıklarda `Faces-Request: partial/ajax`, gövdede `javax.faces.source=servisUpdateForm:j_idt127` (butonun `name`'i, "Oturumu Sonlandır" metniyle bulunur) ve sayfadaki ViewState. Sonra `GET /logout` → `logout_done.html` → `true`.
  - `activitiesViaAjax`: `GET /` → `POST /index.html` ("Son Hareketler Listesi" butonuyla, `servisUpdateForm:j_idt125`) → `activities_p1.xml` → 10 satır.
  - `reusesCookies`: İlk yanıtın Set-Cookie değerleri CookieStore'a yazılır, ikinci istekte `Cookie` başlığıyla gönderilir.
  - `timeoutIsError`: Sunucu yanıtı 11 sn geciktirir; read timeout 10 sn → `LoginResult.Error`, test 15 sn içinde biter.
  - `acceptLanguageTr`: her istekte `Accept-Language: tr-TR,tr` başlığı var.
- [ ] **Step 2:** FAIL.
- [ ] **Step 3:** Akışlar `docs/portal-protocol.md`'deki gibi uygulanır. `JsfForm`: Jsoup ile `servisUpdateForm` bulunur, ViewState okunur, buton metniyle seçilir ve AJAX `FormBody` üretilir (`javax.faces.partial.ajax=true`, `javax.faces.source`, `javax.faces.partial.execute=@all`, `<btn>=<btn>`, `servisUpdateForm=servisUpdateForm`, `javax.faces.ViewState`). Giriş, ViewState içermeyen düz Spring formudur. Zaman aşımları: bağlanma 5 sn, okuma 10 sn. Bu değerler `PortalClient.defaultHttp()` içinde ayarlanır; app kendi soket fabrikasıyla bunu `newBuilder()` üzerinden genişletir.
- [ ] **Step 4:** PASS. **Step 5:** Commit `core: portal client with jsf form handling`.

### Task 5: Saf karar mantığı (yeniden bağlanma politikası ve sürüm karşılaştırma)

**Files:**
- Create: `core/src/main/kotlin/.../core/ReconnectPolicy.kt`, `core/src/main/kotlin/.../core/Version.kt`
- Test: `core/src/test/kotlin/.../core/ReconnectPolicyTest.kt`, `VersionTest.kt`

**Interfaces:**
- Produces:
```kotlin
sealed interface Probe { data object Online : Probe; data object CaptivePortal : Probe; data object NoWifi : Probe }
sealed interface Action { data object Wait : Action; data object Login : Action; data class Stop(val reason: StopReason) : Action }
enum class StopReason { LEFT_GSB, WRONG_CREDENTIALS, USER_DISABLED }
class ReconnectPolicy(val minLoginIntervalMs: Long = 60_000, val maxFailures: Int = 3) {
  fun next(probe: Probe, lastResult: LoginResult?, nowMs: Long): Action
}
fun isNewer(remote: String, local: String): Boolean   // "v1.2.0" / "1.10.0" biçimleri
```

- [ ] **Step 1: Failing tests**
  - `onlineWaits`: Online → Wait.
  - `captiveLogsIn`: CaptivePortal, önceki deneme yok → Login.
  - `rateLimited`: Son girişin üzerinden 30 sn geçmiş → Wait. 61 sn geçmiş → Login.
  - `wrongCredentialsStops`: lastResult=WrongCredentials → Stop(WRONG_CREDENTIALS) (Review Focus 1).
  - `backsOffAfterFailures`: Art arda 3 Error sonrası bekleme 60→120→240 sn ile artar, en fazla 600 sn.
  - `noWifiStops`: NoWifi → Stop(LEFT_GSB).
  - Version: `isNewer("v1.10.0","1.9.2")==true`, `isNewer("1.0.0","1.0.0")==false`, `isNewer("1.0","1.0.1")==false`.
- [ ] **Step 2:** FAIL. **Step 3:** Uygula. **Step 4:** PASS.
- [ ] **Step 5:** Commit `core: reconnect policy and version compare`.

### Task 6: Şifreli profil deposu ve kota önbelleği (app)

**Files:**
- Create: `app/src/main/kotlin/io/github/yyusufak/yurtnet/data/{Profile.kt, Crypto.kt, KeystoreCrypto.kt, ProfileRepository.kt, StateCache.kt, PrefsCookieStore.kt}`
- Create: `app/src/main/res/xml/data_extraction_rules.xml` (her şeyi hariç tut), manifest'te `allowBackup=false`
- Test: `app/src/test/.../data/ProfileRepositoryTest.kt` (JVM, sahte Crypto), `app/src/androidTest/.../data/KeystoreCryptoTest.kt` (cihazda)

**Interfaces:**
- Produces:
```kotlin
data class Profile(val id: String, val alias: String, val tc: String, val password: String)
interface Crypto { fun encrypt(plain: ByteArray): ByteArray; fun decrypt(blob: ByteArray): ByteArray }
class KeystoreCrypto(alias: String = "yurtnet_profiles") : Crypto      // AES/GCM/NoPadding, Android Keystore
class ProfileRepository(file: File, crypto: Crypto) {
  val profiles: StateFlow<List<Profile>>; val selectedId: StateFlow<String?>
  suspend fun add(alias: String, tc: String, password: String): Result<Profile>
  suspend fun remove(id: String); suspend fun select(id: String)
}
class StateCache(dataStore: DataStore<Preferences>) {
  suspend fun save(state: PortalState.LoggedIn, atMs: Long); fun last(): Flow<Pair<PortalState.LoggedIn, Long>?>
  fun isStale(atMs: Long, nowMs: Long): Boolean   // > 5 dk
}
```

- [ ] **Step 1: Failing tests**
  - `addRejectsInvalidTc`: 10 haneli ya da harf içeren TC → `Result.failure`, mesaj "TC kimlik no 11 haneli olmalı".
  - `roundTripsThroughCrypto`: Ekle → yeni repo aynı dosyadan okur → aynı profil. Dosya içeriği düz metin TC'yi içermez.
  - `staleAfterFiveMinutes`: `isStale(0, 299_999)==false`, `isStale(0, 300_001)==true`.
  - androidTest `keystoreRoundTrip`: encrypt→decrypt aynı byte dizisini verir, iki şifreleme birbirinden farklıdır (IV).
- [ ] **Step 2:** `gradlew.bat :app:testDebugUnitTest` → FAIL.
- [ ] **Step 3:** Uygula. Profil listesi tek dosyada (`filesDir/profiles.bin`) JSON olarak ve tümü şifreli tutulur. Sıralama `org.json` ile yapılır, ek bağımlılık yok.
- [ ] **Step 4:** JVM testleri PASS. androidTest, telefon takılınca Task 14'te koşulur.
- [ ] **Step 5:** Commit `app: encrypted profile store and state cache`.

### Task 7: Wi-Fi'a bağlı HTTP ve GSB tespiti (app)

**Files:**
- Create: `app/src/main/kotlin/.../net/{WifiNetworks.kt, GsbDetector.kt, ConnectivityProbe.kt}`, `app/src/main/kotlin/.../AppContainer.kt`

**Interfaces:**
- Consumes: `PortalClient`, `PortalApi`, `Probe` (Task 4-5)
- Produces:
```kotlin
class WifiNetworks(cm: ConnectivityManager) { fun current(): Network?; fun httpFor(network: Network): OkHttpClient }  // socketFactory + network.getAllByName DNS
class GsbDetector(wifi: WifiNetworks) { suspend fun gsbNetwork(): Network? }   // wifi.gsb.gov.tr'ye 3 sn'de HEAD/GET yanıtı geliyorsa
class ConnectivityProbe(wifi: WifiNetworks) { suspend fun probe(): Probe }      // http://connectivitycheck.gstatic.com/generate_204: 204→Online, başka/yönlendirme→CaptivePortal, ağ yok→NoWifi
class AppContainer(context: Context) { val portal: suspend () -> PortalApi?  /* GSB ağı yoksa null */ ; ... }
```

- [ ] **Step 1:** Bu katman cihaz API'lerine bağlı ve JVM testi anlamsız. Doğrulama Task 14'te telefonda: (a) GSBWIFI açık, mobil veri açık → `GsbDetector` Network döner ve portal istekleri Wi-Fi'dan gider (`adb logcat` ile, istek başına ağ kimliği loglanır, yalnızca debug'da). (b) Ev Wi-Fi'ında → null.
- [ ] **Step 2:** Uygula. `ACCESS_NETWORK_STATE` ve `INTERNET` izinleri. `CHANGE_NETWORK_STATE` gerekmez.
- [ ] **Step 3:** `:app:assembleDebug` → BUILD SUCCESSFUL. Commit `app: wifi-bound http and gsb detection`.

### Task 8: Tema ve ana ekran (bağlan/kes, kota, anında açılış)

**Files:**
- Create: `app/src/main/kotlin/.../ui/theme/{Color.kt, Theme.kt}`, `ui/home/{HomeScreen.kt, HomeViewModel.kt, HomeUiState.kt}`, `ui/Navigation.kt`
- Create: `app/src/main/res/drawable/ic_launcher_*` (kendi ikonumuz: sarı zemin üzerine Wi-Fi yayı ve ev; GSB motifi yok)
- Test: `app/src/test/.../ui/home/HomeViewModelTest.kt`

**Interfaces:**
- Consumes: `PortalApi`, `ProfileRepository`, `StateCache`, `AppContainer`
- Produces:
```kotlin
data class HomeUiState(val status: Status, val quotas: List<QuotaPackage>, val updatedAtMs: Long?,
  val profileAlias: String?, val busy: Boolean, val message: String?)
enum class Status { CONNECTED, LOGIN_REQUIRED, NOT_ON_GSB, SITE_CHANGED, UNKNOWN }
class HomeViewModel(portal: suspend () -> PortalApi?, profiles: ProfileRepository, cache: StateCache, clock: () -> Long) {
  val ui: StateFlow<HomeUiState>; fun connect(); fun disconnect(); fun refresh(force: Boolean = false)
}
```

- [ ] **Step 1: Failing tests** (sahte PortalApi)
  - `showsCacheImmediately`: Önbellekte kota var, portal 2 sn gecikmeli → ilk `ui` değeri önbellek kotasını içerir.
  - `notOnGsbMessage`: portal sağlayıcı null döner → `status=NOT_ON_GSB`, message "GSBWIFI'a bağlı değilsin". Hiçbir PortalApi çağrısı yapılmaz (Review Focus 3).
  - `connectUsesSelectedProfile`: `connect()` → `login(tc, pw)` seçili profille bir kez çağrılır, ardından `state()` çağrılır.
  - `noProfilePromptsAdd`: Profil yokken `connect()` → message "Önce bir profil ekle".
  - `siteChanged`: `state()` Unknown döner → `status=SITE_CHANGED`, message "Site değişmiş olabilir, güncellemeyi kontrol et".
  - `refreshRespectsFiveMinutes`: Önbellek 2 dk yaşında → `refresh()` portal çağırmaz. `refresh(force=true)` çağırır.
- [ ] **Step 2:** FAIL. **Step 3:** Uygula. Ekran: üstte durum şeridi, büyük yuvarlak Bağlan/Kes düğmesi, iki kota kartı (kalan/toplam, ilerleme çubuğu, bitiş tarihi, "son güncelleme 3 dk önce · site 5 dk'da bir günceller"), profil seçici. `MainActivity` ilk karede yalnızca önbelleği okur, ağ işi `viewModelScope` içinde.
- [ ] **Step 4:** PASS. Ayrıca `compose-performance` skill'i ile ana ekranın gereksiz yeniden çizimlerine bakılır.
- [ ] **Ek (2026-12-13, spec §11.3 ve §11.6):** Tema hem açık hem koyu paletle yazılır (`YurtNetTheme(darkTheme: Boolean)`); `ThemeMode { SYSTEM, LIGHT, DARK }` DataStore'da tutulur (ayar ekranı Task 12'de). Koyu palet: zemin `#1E1A12`, yüzey `#2A2418`, vurgu `#FFDC6E`, başlık degradesi `#B8641A`→`#C9962E`, başlık yazısı `#9BE29B`. Bu görevden itibaren **tüm kullanıcıya görünen metinler** `res/values/strings.xml`'e yazılır (Kotlin içinde sabit Türkçe metin yok; ViewModel mesajları `@StringRes Int` ya da string kimliği taşır, testler kimliği doğrular). Uygulama adı yalnızca `app_name` dizgisinden okunur.
- [ ] **Step 5:** Commit `app: theme and home screen`.

### Task 9: Profiller ekranı ve profil değiştirme

**Files:**
- Create: `app/src/main/kotlin/.../ui/profiles/{ProfilesScreen.kt, ProfilesViewModel.kt}`
- Test: `app/src/test/.../ui/profiles/ProfilesViewModelTest.kt`

**Interfaces:**
- Produces: `class ProfilesViewModel(...) { fun add(alias, tc, pw); fun remove(id); fun switchTo(id) }`

- [ ] **Step 1: Failing tests**
  - `switchLogsOutThenIn`: Bağlıyken `switchTo(b)` → çağrı sırası `logout()`, sonra `login(b.tc, b.pw)`.
  - `switchAbortsWhenLogoutFails`: `logout()` false → `login` çağrılmaz, message "Mevcut oturum kapatılamadı" (Review Focus 5).
  - `removeSelectedClearsSelection`.
- [ ] **Step 2-4:** FAIL → uygula (şifre alanı gizli, TC alanı sayısal klavye, 11 hane sınırı) → PASS.
- [ ] **Step 5:** Commit `app: profiles screen and switching`.

### Task 10: Son Hareketler ekranı

**Files:**
- Create: `app/src/main/kotlin/.../ui/activity/{ActivityScreen.kt, ActivityViewModel.kt}`

- [ ] **Step 1:** ViewModel testi `loadsAndFilters`: Sahte PortalApi 3 satır döner (biri 0/0) → `ui.rows` 2 satır. "Boşları göster" açılınca 3 satır. Sayfalama yok; ekranın altında "Site yalnızca son 10 kaydı gösterir" notu yer alır.
- [ ] **Step 2-4:** FAIL → uygula (satır: tarih saat · "1,8 GB ↓ 111 MB ↑" · "9 sa 28 dk"; açık oturum rozeti) → PASS.
- [ ] **Step 5:** Commit `app: recent activity screen`.

### Task 11: Düşünce bağlan servisi

**Files:**
- Create: `app/src/main/kotlin/.../service/{ReconnectService.kt, StatusNotification.kt}`
- Modify: `AndroidManifest.xml`: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS`; servis `foregroundServiceType="specialUse"` ve `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`="captive portal session keep-alive"; `exported=false`

**Interfaces:**
- Consumes: `ReconnectPolicy`, `ConnectivityProbe`, `PortalApi`, `ProfileRepository`
- Produces: `ReconnectService.start(context)`, `ReconnectService.stop(context)`

- [ ] **Step 1:** Davranış (spec Hedef 2, seçenek b): Servis yalnızca `HomeViewModel` GSB ağındayken başlatır (uygulama açılışı ya da Bağlan) ve ayar açıksa çalışır. Her 30 sn'de `probe()` → `policy.next()` → Login ise seçili profille `login()`. `Stop` gelince kendini durdurur. `WRONG_CREDENTIALS` durumunda "Şifre hatalı, oto-bağlanma durdu" bildirimi gösterir. `ConnectivityManager.NetworkCallback.onLost` olursa da durur. Bildirimde "Bağlı · 48 ms" ya da "Giriş yapılıyor…" yazar; gecikme son `probe` süresidir.
- [ ] **Step 2:** Döngü mantığı `ReconnectPolicy`'de test edildi (Task 5). Burada `:app:assembleDebug` ve `:app:lintDebug` hatasız geçmeli. `android-permissions-security` skill'iyle manifest gözden geçirilir.
- [ ] **Step 3:** Commit `app: reconnect foreground service`.

### Task 12: Ayarlar, hız testi, DNS rehberi, hakkında

**Files:**
- Create: `app/src/main/kotlin/.../ui/settings/{SettingsScreen.kt, SettingsViewModel.kt}`, `speed/SpeedTest.kt`
- Create: `core/src/main/kotlin/.../core/SpeedMath.kt`, Test: `core/src/test/.../SpeedMathTest.kt`

**Interfaces:**
- Produces: `fun mbps(bytes: Long, nanos: Long): Double`; `class SpeedTest(http: OkHttpClient) { suspend fun run(): SpeedResult }`, `data class SpeedResult(val pingMs: Int, val downMbps: Double, val upMbps: Double, val usedMb: Double)`

- [ ] **Step 1: Failing test** `mbps(12_500_000, 1_000_000_000) == 100.0`.
- [ ] **Step 2-4:** FAIL → uygula → PASS. Hız testi: `https://speed.cloudflare.com/__down?bytes=20000000` indirme, `__up` ile 5 MB yükleme, 5 küçük istekle ping ölçümü (medyan). Düğme metni "Hız testi (~25 MB kotadan düşer)". Ayarlar: "Düşünce otomatik bağlan" (varsayılan açık), "Otomatik güncelle" (varsayılan açık), DNS kartı (`dns.adguard-dns.com` kopyala ve `Settings.ACTION_WIRELESS_SETTINGS` aç; adım metni "Ağ ve internet › Özel DNS › Özel DNS sağlayıcı ana makine adı"), Hakkında (sürüm, GitHub linki, "Resmi değildir. GSB/KYK ile bağlantısı yoktur.", MIT).
- [ ] **Ek (2026-12-13, spec §11):** Ayarlara şunlar da eklenir: "Tema" (Sistem / Açık / Koyu, Task 8'deki `ThemeMode`), "Kota uyarıları" (varsayılan açık; Task 16 okur), "Uygulama kapalıyken de bağlan" (varsayılan açık; Task 17 okur), "Dil" (Android 13+ için `LocaleManager` ile Türkçe/English/Sistem; altında sistem dilini izler). Hakkında'nın üstünde "Site kısayolları" kartı: "Şifremi unuttum" ve "Şifre değiştir" linkleri (tarayıcıda açılır; hedef URL'ler `docs/portal-protocol.md`'deki giriş sayfası bağlantılarından alınır, yoksa `https://wifi.gsb.gov.tr/` açılır — uygulayıcı fixture'lardaki `login_page.html` içindeki linkleri kontrol eder).
- [ ] **Step 5:** Commit `app: settings, speed test, dns guide`.

### Task 13: Otomatik güncelleme

**Files:**
- Create: `app/src/main/kotlin/.../update/{UpdateChecker.kt, UpdateInstaller.kt, UpdateWorker.kt, InstallResultReceiver.kt}`
- Create: `core/src/main/kotlin/.../core/ReleaseParser.kt`, Test: `core/src/test/.../ReleaseParserTest.kt` (fixture: `github_release.json`)
- Modify: manifest → `REQUEST_INSTALL_PACKAGES`, `exported=false` receiver

**Interfaces:**
- Consumes: `isNewer` (Task 5)
- Produces: `data class Release(val tag: String, val apkUrl: String, val sha256: String)`, `object ReleaseParser { fun parse(json: String, sums: String): Release? }`

- [ ] **Step 1: Failing tests:** Örnek release JSON'u ve `SHA256SUMS` metni (`<hex>  yurtnet-1.1.0.apk`) → `Release("v1.1.0", ".../yurtnet-1.1.0.apk", "<hex>")`. APK varlığı yoksa ya da özet yoksa `null`.
- [ ] **Step 2-4:** FAIL → uygula → PASS. Akış: `UpdateWorker` (WorkManager, günde 1, ağ gerekli; yalnızca "Otomatik güncelle" açıksa) `https://api.github.com/repos/yYusufAk/yurtnet/releases/latest` adresini sorgular. Sürüm yeniyse APK'yı `cacheDir`'e indirir, SHA-256'yı doğrular (uyuşmazsa siler ve kurmaz), `PackageInstaller` oturumu açar; API 31+ için `setRequireUserAction(USER_ACTION_NOT_REQUIRED)`. Kullanıcı onayı gerekirse bildirim "YurtNet güncellemesi hazır, kurmak için dokun". İndirme yalnızca internet açıkken yapılır; GSB'de giriş yoksa iş ertelenir.
- [ ] **Step 5:** Commit `app: self-update from github releases`.

### Task 14: İmza, telefonda uçtan uca doğrulama, README

**Files:**
- Create: `README.md` (TR: ne yapar, güvenlik notları, kurulum, "resmi değildir"), `LICENSE` (MIT), `app/keystore.properties.example`
- Modify: `app/build.gradle.kts` → release signing, `keystore.properties`'ten okunur. Anahtar `C:\Users\akyus\claude\yurtnet-keys\release.jks` (depo dışında; sahibe yedeklemesi söylenir). R8 minify açık.

- [ ] **Step 1:** `gradlew.bat :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleRelease` → hepsi geçer.
- [ ] **Step 2 (telefon USB'de, yurt ağında):** `adb install -r app-release.apk`, ardından `gradlew.bat :app:connectedDebugAndroidTest` (Keystore testi).
- [ ] **Step 3:** `adb shell am start -W -S -n io.github.yyusufak.yurtnet/.MainActivity`, 5 kez → TotalTime medyanı ≤ 500 ms.
- [ ] **Step 4:** El ile kontrol listesi (yurt ağında): profil ekle → Bağlan → kota görünür; Oturumu kapat → portal giriş sayfası gelir; oto-bağlanma: tarayıcıdan çıkış yap → ≤ 60 sn içinde yeniden bağlanır, bildirim güncellenir; yanlış şifreli profil → oto-bağlanma durur; Son Hareketler temiz; hız testi sonuç verir; mobil veri açıkken portal istekleri Wi-Fi'dan gider; GSB dışı Wi-Fi'da "GSBWIFI'a bağlı değilsin".
- [ ] **Step 5:** `ux-heuristics` skill'iyle ekran görüntüleri üzerinden kullanılabilirlik denetimi; ciddi (3+) bulgular düzeltilir. Ardından `/code-review` ve `security-review`.
- [ ] **Step 6:** Commit `release: signing, readme, license`. GitHub deposu ve Release için sahibe sorulur.

---

## Ek görevler (spec §11, 2026-12-13)

**Yürütme sırası:** 8, 9, 10, 11, 12, 13, 15, 16, 17, 18, 20, 19, en son 14 (uçtan uca doğrulama ek görevleri de kapsar: Task 14 Step 4 listesine her ek görevin el ile kontrolü eklenir).

### Task 15: Bağlantı kalitesi geçmişi

**Files:**
- Create: `core/src/main/kotlin/.../core/QualityLog.kt`, Test: `core/src/test/.../QualityLogTest.kt`
- Create: `app/src/main/kotlin/.../data/QualityStore.kt`, `ui/quality/{QualityScreen.kt, QualityViewModel.kt}`
- Modify: `ConnectivityProbe` ya da `ReconnectService` → her yoklamada örnek kaydeder

**Interfaces:**
- Produces (core, saf):
```kotlin
data class Sample(val atMs: Long, val latencyMs: Int?)          // null = başarısız
data class Bucket(val startMs: Long, val count: Int, val failures: Int, val medianMs: Int?, val p90Ms: Int?)
object QualityLog {
  const val BUCKET_MS = 300_000L; const val KEEP_MS = 7 * 24 * 3_600_000L
  fun bucketize(samples: List<Sample>): List<Bucket>             // 5 dk dilimler, startMs = floor(atMs / BUCKET_MS) * BUCKET_MS
  fun prune(buckets: List<Bucket>, nowMs: Long): List<Bucket>    // KEEP_MS'den eskileri atar
  fun merge(old: List<Bucket>, new: List<Bucket>): List<Bucket>  // aynı startMs birleşir (count/failures toplanır, medyan ağırlıklı yaklaşık)
  fun worstHours(buckets: List<Bucket>, zone: java.time.ZoneId): List<Int> // günün saatleri (0-23), başarısızlık oranı + medyan gecikmeye göre en kötü 3
}
```
- [ ] **Step 1: Failing tests:** `bucketizeGroupsByFiveMinutes` (3 örnek 00:01, 00:04, 00:06 → 2 dilim), `failuresCounted` (null gecikme → failures), `pruneDropsOlderThanSevenDays`, `mergeSameBucket`, `worstHoursRanksFailuresFirst`.
- [ ] **Step 2-4:** FAIL → uygula → PASS. `QualityStore`: `filesDir/quality.json` (dilimler; kotlinx değil Android `org.json`), yazmalar `Dispatchers.IO` + Mutex, örnekler bellekte biriktirilip en geç 5 dk'da bir diske yazılır. Ekran (ana ekrandan "Bağlantı kalitesi" kartı ile açılır): son 24 saatin gecikme çizgisi ve başarısızlık çubukları (Compose `Canvas`, ek kütüphane yok), altında "En kötü saatler: 21:00, 22:00, 23:00" ve "Son 7 gün: %X başarısız yoklama". Kayıtlar telefondan çıkmaz; "Geçmişi sil" düğmesi.
- [ ] **Step 5:** Commit `app: connection quality history`.

### Task 16: Kota uyarıları

**Files:**
- Create: `core/src/main/kotlin/.../core/QuotaAlerts.kt`, Test: `core/src/test/.../QuotaAlertsTest.kt`
- Create: `app/src/main/kotlin/.../notify/QuotaNotifier.kt`

**Interfaces:**
```kotlin
enum class AlertKind { GENERAL_80, GENERAL_95, SOCIAL_EMPTY }
data class QuotaAlert(val kind: AlertKind, val key: String)      // key = "${kind}:${type}:${end}"
object QuotaAlerts { fun due(quotas: List<QuotaPackage>, sent: Set<String>): List<QuotaAlert> }
```
- [ ] **Step 1: Failing tests:** `general80` (TOTAL kalan %19 → GENERAL_80), `general95BothDue` (kalan %4, hiçbiri gönderilmemiş → yalnızca GENERAL_95; 80 ayrıca gönderilmez), `socialEmpty` (SOCIAL kalan 0 → SOCIAL_EMPTY), `notRepeated` (key `sent` içinde → boş), `newPeriodResets` (bitiş tarihi farklı → yeniden).
- [ ] **Step 2-4:** FAIL → uygula → PASS. `QuotaNotifier`: kota her çekildiğinde (ana ekran, servis, widget işi) çağrılır; ayar açıksa bildirim kanalı "Kota" ile bildirir, gönderilen anahtarları DataStore'da saklar (en fazla 20). Metinler: "Genel kotanın %80'ini kullandın", "Genel kotanın %95'ini kullandın", "Sosyal medya kotan bitti".
- [ ] **Step 5:** Commit `app: quota alerts`.

### Task 17: Uygulama kapalıyken otomatik bağlanma

**Files:**
- Create: `app/src/main/kotlin/.../service/{WifiWatch.kt, BootReceiver.kt, NetworkEventReceiver.kt, AutoLoginWorker.kt}`
- Modify: manifest → `RECEIVE_BOOT_COMPLETED`, alıcılar `exported` gerektiği kadar (BootReceiver `exported=true` yalnızca BOOT_COMPLETED/LOCKED_BOOT_COMPLETED için; NetworkEventReceiver `exported=false`)

- [ ] **Step 1:** Davranış (spec §11.5): Ayar açıksa `WifiWatch.register(context)` → `ConnectivityManager.registerNetworkCallback(NetworkRequest(TRANSPORT_WIFI, NOT_VPN), pendingIntent)` (FLAG_MUTABLE gerekmez; `FLAG_IMMUTABLE` + açık bileşen). Uygulama açılışında ve BOOT_COMPLETED'de kaydedilir; ayar kapanınca `unregisterNetworkCallback(pendingIntent)`. Alıcı bir **expedited** `AutoLoginWorker` sıraya koyar (benzersiz iş, KEEP). İş: GSB ağı mı → `probe()` → giriş gerekiyorsa ve kilit yoksa `ReconnectPolicy` ile giriş → sonra `ReconnectService.start` dener; `ForegroundServiceStartNotAllowedException` olursa 15 dk'lık periyodik `AutoLoginWorker` (ağ kısıtlı) planlar ve bunu ayarlarda "Arka plan kısıtlı: 15 dk'da bir kontrol" olarak gösterir. Yanlış şifre kilidi kalıcıdır (Task 11 taşıması): kilitliyse hiçbir şey yapmaz.
- [ ] **Step 2:** Saf karar kısmı (kilit / ayar / GSB / probe → yapılacak iş) `AutoLoginDecision` olarak ayrılır ve JVM testi yazılır: `lockedDoesNothing`, `settingOffDoesNothing`, `notGsbDoesNothing`, `captiveLogsIn`, `onlineStartsWatchOnly`.
- [ ] **Step 3:** Ayarlar ekranında Xiaomi/HyperOS ve benzeri için "Otomatik başlatma iznini aç" rehber kartı (üretici `Build.MANUFACTURER` xiaomi/redmi/poco ise gösterilir; `ACTION_APPLICATION_DETAILS_SETTINGS` açar) ve "Pil optimizasyonundan çıkar" bağlantısı (`ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS`; izin istemez).
- [ ] **Step 4:** `:app:testDebugUnitTest`, `:app:assembleDebug`, `:app:lintDebug` geçer; `android-permissions-security` ve `android-intent-security` skill'leriyle alıcılar gözden geçirilir.
- [ ] **Step 5:** Commit `app: auto-login while app is closed`.

### Task 18: Ana ekran widget'ı

**Files:**
- Create: `app/src/main/kotlin/.../widget/{QuotaWidget.kt, QuotaWidgetReceiver.kt, ConnectAction.kt}`, `res/xml/quota_widget_info.xml`
- Modify: `gradle/libs.versions.toml` → `androidx.glance:glance-appwidget:1.1.1`

- [ ] **Step 1:** Widget (2x1 ve 4x1 boyutları) `StateCache.last()`'tan okur: iki paket için kalan GB ve küçük ilerleme çubuğu, "3 dk önce" etiketi, Bağlan düğmesi. Kendisi ağ isteği yapmaz. Bağlan → `AutoLoginWorker` (Task 17) tek seferlik expedited iş; sonuç gelince widget güncellenir. StateCache her kaydedildiğinde `QuotaWidget().updateAll(context)` çağrılır. Tema: sistem açık/koyu.
- [ ] **Step 2:** Saf biçimlendirme (`widgetLine(pkg): String`, ör. "Genel 12,4 / 32 GB") JVM testi.
- [ ] **Step 3:** `:app:assembleDebug` geçer. Telefonda (Task 14) widget eklenip görüntüsü alınır.
- [ ] **Step 5:** Commit `app: home screen quota widget`.

### Task 19: İngilizce arayüz

**Files:**
- Create: `app/src/main/res/values-en/strings.xml`, `res/xml/locales_config.xml`
- Modify: manifest `android:localeConfig`

- [ ] **Step 1:** `values/strings.xml`'deki her dizginin İngilizcesi yazılır (doğal, kısa; "GSBWIFI" ve site terimleri aynen). Çoğul gerektirenler `plurals`. "Resmi değildir. GSB/KYK ile bağlantısı yoktur." → "Unofficial. Not affiliated with GSB/KYK."
- [ ] **Step 2:** Test: `StringParityTest` (JVM; iki XML dosyasını okuyup ad kümelerinin aynı olduğunu ve biçim yer tutucularının (`%1$s`, `%d`) eşleştiğini doğrular). `:app:lintDebug` MissingTranslation hatası vermez.
- [ ] **Step 5:** Commit `app: english translation`.

### Task 20: Yurt yemek menüsü

Kaynak araştırması (`.superpowers/sdd/2026-12-13-yurtnet-android-v1/research-menu-and-name.md`): KYK'nın resmi merkezi menü sayfası/API'si yok, menüler il bazında; üçüncü taraf siteler kazınmaz. Karar: il + ay başına JSON dosyaları depoda `menus/` altında; uygulama `https://raw.githubusercontent.com/yYusufAk/yurtnet/main/menus/<yyyy-MM>/<il>.json` çeker, APK'da `assets/menus/` altında gömülü yedek bulunur, son başarılı indirme `filesDir/menus/` altında önbelleklenir. Depo henüz yokken indirme 404 verir: sessizce gömülü/önbellek veriye düşülür.

**Files:**
- Create: `core/src/main/kotlin/.../core/Menu.kt` (model + `MenuParser`), Test: `core/src/test/.../MenuParserTest.kt`, fixture `core/src/test/resources/fixtures/menu_ankara_2026-12.json`
- Create: `app/src/main/kotlin/.../menu/{MenuRepository.kt}`, `ui/menu/{MenuScreen.kt, MenuViewModel.kt}`, `app/src/main/assets/menus/index.json`
- Create: `menus/README.md` (biçim ve katkı notu), `menus/index.json`

**Interfaces:**
```kotlin
// Bir öğün: sıralı kalemler; her kalem bir ya da daha fazla seçenek ("A / B" seçmeli gösterimi)
data class Meal(val items: List<List<String>>, val kcal: Int?)
data class DayMenu(val date: java.time.LocalDate, val breakfast: Meal?, val dinner: Meal?)
data class MonthMenu(val city: String, val month: java.time.YearMonth, val source: String?, val updated: java.time.LocalDate?, val days: Map<java.time.LocalDate, DayMenu>)
object MenuParser { fun parse(json: String): MonthMenu? }   // kotlinx-serialization-json; bozuk/eksik → null, tek bozuk gün → o gün atlanır
```
JSON şeması: `{"city":"ankara","month":"2026-12","source":"…","updated":"2026-12-11","days":{"2026-12-13":{"breakfast":["Örnek Kahvaltılık",…] | [["A","B"],…],"dinner":[["Örnek Çorba A","Örnek Çorba B"],["Örnek Ana Yemek A","Örnek Ana Yemek B"],…],"kcal":{"breakfast":null,"dinner":null}}}}` — kalem listesinde düz dizgi tek seçenekli kalem demektir.
`index.json`: `{"cities":{"ankara":["2026-12"], …}}` — il anahtarı küçük harf ASCII (ör. `istanbul`, `izmir`, `sanliurfa`), görünen adlar uygulamadaki 81 il listesinden.

- [ ] **Step 1: Failing tests:** `parsesMixedItems` (düz dizgi ve iç liste karışık), `badDaySkipped`, `garbageReturnsNull`, `kcalOptional`, `datesOutsideMonthIgnored`.
- [ ] **Step 2-4:** FAIL → uygula → PASS. Fixture araştırma raporundaki Ankara 13 Aralık örneğinden kısa (3 gün) hazırlanır.
- [ ] **Step 5:** `MenuRepository(city)`: önce önbellek/gömülü veri hemen döner (açılış ağ beklemez), sonra arka planda indirme (günde en fazla 1, yalnızca internet varken — portal girişi yapılmışken; Wi-Fi'a bağlanma zorunluluğu yok, menü kişisel veri içermez). İl seçimi DataStore'da; ilk açılışta il seçtirilir (arama kutulu 81 il listesi).
- [ ] **Step 6:** Ekran (ana ekrandaki "Yemek menüsü" kartından açılır, kart bugünün akşam yemeğinin ilk iki kalemini gösterir): üstte tarih başlığı ve ‹ › oklarıyla önceki/sonraki gün, yatay kaydırma da gün değiştirir; "Bugün" düğmesi; Kahvaltı ve Akşam kartları (seçmeli kalemler "Örnek Çorba A / Örnek Çorba B" biçiminde), kalori varsa küçük etiket; sağ üstte ay görünümü (takvim ızgarası, menüsü olan günler noktalı, dokununca o güne gider). Veri yoksa "Bu ay için {il} menüsü henüz eklenmedi" ve depo katkı notu. Her ekranın altında "Resmi değildir; yurduna göre değişebilir." Metinler strings.xml'de (Task 19 İngilizcesini ekler; Task 19 bu görevden sonra çalışırsa bu dizgileri de kapsar).
- [ ] **Step 7:** `:core:test`, `:app:testDebugUnitTest`, `:app:assembleDebug` geçer.
- [ ] **Step 8:** Commit `app: dorm meal menu`.

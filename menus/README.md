# Yemek menüleri

YurtNet'in "Yemek menüsü" ekranı bu klasördeki dosyaları okur. Menülerin resmî bir kaynağı yok. Şu anki veri (Samsun) gayriresmî [kykyurtmenu.com](https://kykyurtmenu.com) sitesinin aylık arşiv sayfasından alınıyor:

```
python scripts/fetch_menu.py samsun 2026-12 menus app/src/main/assets/menus
```

Site ayı parça parça yayınlar; komut haftada bir tekrar çalıştırılır (herkese açık menü deposu kurulunca GitHub Actions ile) ve yalnızca yeni günleri indirir. Seçenekler (`A / B`) sitenin gün sayfalarından alınır; site bu sayfaları (`?date=`) robots.txt'de tarayıcılara kapatmıştır. **Uygulama ya da bu veri herkese açık dağıtılmadan önce site sahibinden izin alınmalıdır.** Bir ilin dosyası yurt panosundan elle de girilebilir (aşağıdaki biçimde).

Uygulama menüleri yalnızca şu adreslerden çeker (başka hiçbir yere istek göndermez, kişisel veri göndermez):

- `https://raw.githubusercontent.com/yYusufAk/yurtnet/main/menus/index.json`
- `https://raw.githubusercontent.com/yYusufAk/yurtnet/main/menus/<yyyy-MM>/<il>.json`

Aynı il ve ay için günde en fazla bir kez indirir. İndirme olmazsa (internet yok, GSBWIFI'a henüz giriş yapılmamış, dosya yok) sessizce telefondaki son kopyayı ya da APK içindeki kopyayı gösterir.

## Dosya yerleşimi

```
menus/
  index.json
  2026-12/
    ankara.json
    istanbul.json
  2027-01/
    ankara.json
```

`<il>` küçük harf ASCII anahtardır, Türkçe harfler karşılıklarıyla yazılır: `istanbul`, `izmir`, `sanliurfa`, `igdir`, `kahramanmaras`. Anahtarların tam listesi uygulamadaki 81 il listesidir (`core/src/main/kotlin/io/github/yyusufak/yurtnet/core/Cities.kt`).

## Ay dosyası (`<yyyy-MM>/<il>.json`)

```json
{
  "city": "ankara",
  "month": "2026-12",
  "source": "örnek: yurt panosu / il duyurusu",
  "updated": "2026-12-11",
  "days": {
    "2026-12-13": {
      "breakfast": ["Örnek Omlet", "Örnek Kroket", "Örnek Kek", "Örnek Peynir", "Örnek Ekmek"],
      "dinner": [
        ["Örnek Çorba A", "Örnek Çorba B"],
        ["Örnek Ana Yemek A", "Örnek Ana Yemek B"],
        ["Örnek Pilav"],
        ["Örnek Tatlı"]
      ],
      "kcal": { "breakfast": null, "dinner": null }
    }
  }
}
```

- `city` ve `month` zorunlu ve dosyanın yerine uymalıdır (`ankara` / `2026-12`); uymayan dosya kullanılmaz.
- `source` ve `updated` (`yyyy-MM-dd`) isteğe bağlıdır. Telefonda hem indirilmiş hem APK içinde kopya varsa `updated` daha yeni olan kullanılır.
- `days` anahtarları `yyyy-MM-dd` tarihleridir ve dosyanın ayında olmalıdır; başka aydaki günler yok sayılır. Her gün `breakfast` (kahvaltı) ve/veya `dinner` (akşam) içerir.
- Bir öğün, sıralı kalemlerin listesidir. Düz bir dizgi tek seçenekli kalemdir; iç liste seçmeli kalemdir ve ekranda `Örnek Çorba A / Örnek Çorba B` biçiminde gösterilir. İkisi aynı listede karışık olabilir.
- `kcal` isteğe bağlıdır (`breakfast` / `dinner` için sayı ya da `null`). Kaynaklar kaloride birbirini tutmuyor, bilmiyorsan yazma.
- Bozuk bir gün atlanır, diğer günler çalışır. Dosya hiç okunamazsa o ay "eklenmedi" görünür.
- Sınırlar: dosya en çok 256 KB; öğün başına en çok 40 kalem, kalem başına en çok 10 seçenek, her metin en çok 120 karakter. Fazlası atılır / kesilir.
- Yukarıdaki örnek yalnızca biçimi göstermek içindir, gerçek menü değildir.

## `index.json`

Hangi il için hangi ayların bulunduğunu söyler. Uygulama dosyayı yalnızca burada listelenmişse indirir:

```json
{ "cities": { "ankara": ["2026-12", "2027-01"], "istanbul": ["2026-12"] } }
```

## Menü ekleme

1. `menus/<yyyy-MM>/<il>.json` dosyasını yukarıdaki biçimde ekle ya da güncelle.
2. `menus/index.json` içine ilin ay listesini ekle.
3. `main` dalına gönder (ya da pull request aç). Uygulamalar bir sonraki günlük kontrolde alır.
4. İstersen aynı dosyaları `app/src/main/assets/menus/` altına da kopyala (aynı yerleşim, `index.json` dahil) ve yeni sürüm çıkar: interneti olmayan telefonlar da o menüyü görür.

"Resmî değildir; yurduna göre değişebilir." uyarısı her menü ekranında görünür; menüler bilgilendirme amaçlıdır.

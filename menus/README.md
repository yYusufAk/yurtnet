# 🍽️ Yemek menüleri

YurtNet, **Yemek** ekranındaki menüleri bu klasörden okur. Çoğu il kendiliğinden güncellenir. Bazı iller için ise hiçbir kaynağımız yok; onları öğrenciler ekleyebilir.

## 📸 İlimin menüsü yok, nasıl eklerim?

Kod bilmene gerek yok, iki dakika sürer:

1. Yurdundaki **yemek listesinin fotoğrafını çek**. Yazılar okunsun yeter.
2. **[Bu formu aç](https://github.com/yYusufAk/yurtnet/issues/new?template=menu.yml)** (ücretsiz bir GitHub hesabı ister).
3. İlini ve ayı yaz, fotoğrafı kutuya bırak, **Submit new issue**'ya bas.

Bu kadar. Listeyi biz yazıya çevirip ekleriz, ertesi gün uygulamada görünür.

> ⚠️ Form herkese açıktır. Fotoğrafta adın, TC numaran, oda numaran ya da bir insan yüzü olmasın.

## 🛠️ Kendim eklemek istiyorum (pull request)

<details>
<summary>Dosya biçimi</summary>

İki dosyaya dokunursun.

**1. Menünün kendisi:** `menus/<yıl-ay>/<il>.json`, örneğin `menus/2027-01/van.json`

```json
{
  "city": "van",
  "month": "2027-01",
  "manual": true,
  "updated": "2027-01-03",
  "days": {
    "2027-01-04": {
      "breakfast": ["Haşlanmış Yumurta", "Simit", "Beyaz Peynir"],
      "dinner": [
        ["Mercimek Çorba", "Yayla Çorba"],
        ["Tavuk Sote", "Etli Nohut"],
        "Pirinç Pilavı",
        "Ayran"
      ]
    }
  }
}
```

- `city` il adının küçük harfli, Türkçe karaktersiz hali: `van`, `agri`, `sanliurfa`, `igdir`.
- Her öğün bir listedir. **Seçmeli yemekler iç içe listeye** yazılır: `["Mercimek Çorba", "Yayla Çorba"]`.
- Bir günün yalnızca kahvaltısı ya da yalnızca akşamı olabilir. Bilmediğin günü hiç yazma.
- `"manual": true` otomatik güncellemenin bu dosyaya dokunmamasını sağlar.

**2. Liste:** `menus/index.json` içine ilini ve ayını ekle. Uygulama yalnızca burada yazan dosyaları indirir.

```json
{ "cities": { "van": ["2027-01"] } }
```

</details>

## 📌 Bilmen gerekenler

- Uygulama bir ilin menüsüne **günde bir kez** bakar, yeni eklenen menü en geç ertesi gün görünür.
- Menüler resmî değildir, yurttan yurda değişebilir.

# YurtNet yeni arayüz tasarımı (Jetpack Compose'a uygulanacak)

Tasarım dili: sakin, nötr zemin ve tek vurgu rengi. Bağlantı durumu ilk bakışta okunur, sık kullanılan her şey en fazla iki dokunuş uzakta. Mevcut özelliklerin hepsi korunur, yeni özellik eklenmez. Ayrıntılı ekran düzeni için aynı klasördeki prototip.html dosyasına bak (HTML prototip, yalnızca referans).

## Renkler
| Rol | Açık tema | Koyu tema |
|---|---|---|
| Zemin (background) | #F4F6F7 | #0C1013 |
| Yüzey (surface) | #FFFFFF | #151B1F |
| Yüzey 2 (surfaceVariant) | #E9EEF0 | #1F272C |
| Metin (onSurface) | #0F1A1F | #E6ECEF |
| Vurgu (primary) | #0B7A62 | #4DCFAE |
| Vurgu kabı (primaryContainer) | #D6F0E7 | #123A30 |
| Sosyal kota | #2F5FD0 | #7EA6FF |
| Tehlike (error) | #B42318 | #FF8A80 |

Koyu tema saf siyah değil, hafif mavi-gri. Tüm metinler arka planına karşı en az 4,5:1 kontrastta olmalı. Turuncu üst bant ve sarı/krem zeminler kaldırılır.

## Yazı (Inter, ağırlık yalnızca 400/600/700)
Ekran başlığı 22 · Kota rakamı 20 · Kart başlığı 17 · Satır başlığı 16 · Gövde 15 · Açıklama/etiket 13

## Gezinme
Alt gezinme çubuğu, 4 sekme, her ekranda görünür:
- **Ana sayfa:** bağlantı durumu ve tek eylem, kota, bu akşamın yemeği, gecikme ve son hareketler kısayolu
- **Yemek:** şehir seçimi, hafta şeridi, kahvaltı / akşam
- **Araçlar:** hız testi, bağlantı kalitesi, son hareketler, reklam engelleme, şifre sayfaları
- **Ayarlar:** kısa gruplar: Bağlantı, Hesap ve bildirim, Görünüm, Güncelleme
Profil değiştirme her an üst sağdaki "ben" düğmesinde.

## Neler değişti
1. Turuncu degrade üst bant ve sarı krem zemin → nötr açık gri zemin, tek yeşil vurgu.
2. En büyük öğe "Kes" düğmesiydi, durum küçük bir rozetti → en üstte durum kartı: "Bağlısın" / "Bağlı değilsin", ne zamandır ve tek net düğme.
3. Profiller, Son hareketler, Ayarlar en alttaki dört düğmeydi → alt gezinme çubuğu.
4. Ayarlar uzun tek sayfaydı (hız testi, DNS, şifre bağlantıları dahil) → bunlar Araçlar sekmesine, Ayarlar kısa gruplara.
5. Açık temada sarı üstüne sarı "Geri", "Düzenle", "Göster", "Takvim" → geri ok simgesi, düzenle/sil simge düğmeleri.
6. İki kota kartında aynı bitiş tarihi iki kez yazıyordu → tek kota kartı, iki çubuk, tarih bir kez; sosyal mavi, toplam yeşil.

## Ana ekran widget'ı
"Bağlı · GSBWIFI  16:30", "Toplam 21,9 / 32 GB", "Sosyal 5 / 5 GB" ve tam okunan tek düğme ("Bağlantıyı kes" / "Bağlan"). Durum yazıyla da söylenir; bugünkü widget'ta "Bağlı" yazısı sarı düğmenin içinde kesiliyor, bu düzeltilir.

# Ses Kaynakları (CC0) — Tesbik v0.3.0

Tesbik v0.3.0, sentetik seslerin yerine **gerçek CC0 kayıtlarından** üretilen 43 mono OGG klibi kullanır. 5 malzeme (Kuka, Kehribar, İnci, Oltu, Yeşim) için 8'er tekil darbe, durak/tur geçişi için 3 klip `app/src/main/res/raw/` altında yer alır.

Yeni malzemeler mevcut CC0 setlerini paylaşır; `res/raw/` altına yeni dosya eklenmez: **Ateş Kehribar** `bead_kehribar_*`, **Firuze** doğal taş tınısına en yakın `bead_yesim_*`, **Abanoz Ağacı** ise `bead_kuka_*` kliplerini kullanır.

> **Önemli not:** Bu kaynaklar, uygulamanın ses paletini denemek için seçilmiş **gerçek CC0 Foley / malzeme yer tutucularıdır**; birebir tesbih boncuğu kaydı değildir. Daha sonra istenirse aynı dosya adlarıyla gerçek tesbih kayıtları (ör. kendi çektiğiniz boncuk videoları/sesleri) ile değiştirilebilir. Ham Freesound önizleme dosyaları telif/lisans takibi için repoya **eklenmemiştir**; yalnızca işlenmiş 43 OGG klip repodadır.

## Kaynak Doğrulaması

Her kaynağın Freesound sayfası 2026-12-29 tarihinde `curl` ile indirilip HTML'i incelendi. Altı sayfanın tamamında lisans bağlantısı **`https://creativecommons.org/publicdomain/zero/1.0/`** ve sayfa rozetinde **“Creative Commons 0”** ifadesi doğrulandı. CC BY, ticari kullanımı yasaklı, BBC arşivi veya lisansı belirsiz hiçbir dosya kullanılmadı. Tüm klipler 48 kHz, mono, OGG Vorbis (`-c:a libvorbis -q:a 5 -ar 48000 -ac 1`) olarak `tools/process_real_sounds.py` ile üretildi.

| Set | Kaynak Freesound URL | Yükleyen | Başlık | Lisans | Açıklama | Dönüştüğü dosyalar |
|---|---|---|---|---|---|---|
| **Kuka Ağacı (ahşap)** (`kuka`) | [https://freesound.org/people/GammaGool/sounds/855313/](https://freesound.org/people/GammaGool/sounds/855313/) | GammaGool | Wooden Stick Taps | [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/) (`cc0_badge=True`) | Several clicks from two thin wooden sticks hitting each other. | `bead_kuka_0.ogg … bead_kuka_7.ogg` (8 klip) |
| **Sıkma Kehribar (reçine/plastik)** (`kehribar`) | [https://freesound.org/people/deleted_user_7146007/sounds/383863/](https://freesound.org/people/deleted_user_7146007/sounds/383863/) | deleted_user_7146007 | Plastic Click Hit | [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/) (`cc0_badge=True`) | Plastic Click Hit | `bead_kehribar_0.ogg … bead_kehribar_7.ogg` (8 klip) |
| **Doğal İnci (parlak inci/cam boncuk tıklaması)** (`inci`) | [https://freesound.org/people/jaset13045/sounds/347928/](https://freesound.org/people/jaset13045/sounds/347928/) | jaset13045 | rosary.wav | [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/) (`cc0_badge=True`) | hit the beads from a rosary. | `bead_inci_0.ogg … bead_inci_7.ogg` (8 klip) |
| **Oltu Taşı (siyah mermer)** (`oltu`) | [https://freesound.org/people/Scottrex05/sounds/593486/](https://freesound.org/people/Scottrex05/sounds/593486/) | Scottrex05 | Marble hitting marble.wav | [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/) (`cc0_badge=True`) | The sound of black marble hitting marble. Recorded on a Zoom H6 Recorder | `bead_oltu_0.ogg … bead_oltu_7.ogg` (8 klip) |
| **Zümrüt Yeşim (sert taş)** (`yesim`) | [https://freesound.org/people/xtra1/sounds/858891/](https://freesound.org/people/xtra1/sounds/858891/) | xtra1 | Stone on Stone Hit | [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/) (`cc0_badge=True`) | Took two apple-sized stones and hit them together in front of a Fifine HyperX. Needed the effect for my wilderness survival game, Cold Ground, which as of June 2026 is in development. | `bead_yesim_0.ogg … bead_yesim_7.ogg` (8 klip) |
| **Durak / tur geçişi (küçük metal tık)** (`durak`) | [https://freesound.org/people/kyles/sounds/450874/](https://freesound.org/people/kyles/sounds/450874/) | kyles | tap hammer small piece of metal gentle hits.wav | [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/) (`cc0_badge=True`) | tap hammer small piece of metal gentle hits | `durak_hit_0.ogg … durak_hit_2.ogg` (3 klip) |

### Kaynak Önizleme URL'leri (ham dosyalar repoda yok)

| Kaynak ID | Freesound önizleme (OGG) |
|---|---|
| 855313 | https://cdn.freesound.org/previews/855/855313_8908475-lq.ogg |
| 383863 | https://cdn.freesound.org/previews/383/383863_7146007-lq.ogg |
| 347928 | https://cdn.freesound.org/previews/347/347928_6350689-lq.ogg |
| 593486 | https://cdn.freesound.org/previews/593/593486_12595642-lq.ogg |
| 858891 | https://cdn.freesound.org/previews/858/858891_18963922-lq.ogg |
| 450874 | https://cdn.freesound.org/previews/450/450874_612689-lq.ogg |

İşleme başlamadan önce ham önizlemeler `/tmp/tesbik_raw_sources/raw/<FreesoundID>.ogg` altına indirildi (`-hq.ogg` bu kaynaklarda 404 verdiği için Freesound sayfasındaki `data-ogg` yani `-lq.ogg` önizlemeleri kullanıldı; `-hq.mp3` mevcuttu ancak görevde belirtildiği gibi `data-ogg` tercih edildi).

### Değerlendirilip Elenen Adaylar

- `freesound.org/people/Scottrex05/sounds/606963/` ve `freesound.org/people/loganzsound/sounds/852504/`: sayfalar 404 döndü (kaldırılmış/yok).
- `Anthousai / glass beads 01-02` (`399002`, `399006`, CC0): cam boncuklar parlak olmakla birlikte kayıtlar yoğun çoklu temaslardan oluşuyor; yalnızca 2–3 gerçekten izole tekil vuruş çıktı, 8 temiz klip için yeterli değildi. Bu yüzden İnci için 11 izole tek vuruşu bulunan `jaset13045 / rosary.wav` (`347928`, CC0) seçildi.
- `Anzbot / Wooden clicks.wav` (`565027`, CC0): 8 vuruş vardı fakat en az üçü 16–54 ms sonra ikinci/üçüncü ahşap çarpması içeriyordu; tekil darbe koşulunu sağlamak için daha temiz olan `GammaGool / Wooden Stick Taps` (`855313`, CC0, 8 eşit aralıklı tekil tık) seçildi.
- `purplereptar / Rattle.wav` (`449440`, CC0): seviyesi düşük ve yoğun çıngırak; tekil vuruşlar net ayrışmıyordu.
- `mananimal / dig stones` (`252028`, CC0): 138 s boyunca yoğun/örtüşen taş sesi ve 5 kırpılmış örnek içeriyordu.
- `Olichite / FX_MARBLES_IN_HAND_MOVING` (`238889`, CC0): tekil vuruşlar var ancak parlak cam bilye karakteri (~8,5 kHz) İnci/Cam ile çakışıyordu; daha tok taş dokusu için `xtra1 / Stone on Stone Hit` (`858891`, CC0) seçildi.
- `kyles / tap hammer small piece of metal gentle hits` (`450874`, CC0) durak için 23 temiz metal vuruş içeriyor; müzikal çan/uzun çınlama içermeyen 57–60 ms kuru metal tıkları seçildi.

## İşleme Kuralları

- Çıktı: **48 kHz, mono, OGG Vorbis `-q:a 5`**; 5 × 8 = 40 boncuk klibi + 3 durak klibi = **43 klip**.
- **Darbe kırpma:** Vuruş başlangıcından en fazla 1 ms önce başlatıldı (0.6 ms raised-cosine fade-in ile pop önlendi); kuyruk doğal sönümü takiben 4 ms raised-cosine fade-out + 2 ms son temizlik fade'i ile sıfıra kapatıldı. Oltu (siyah mermer) kaydındaki ikincil zıplamalar kliplere girmeden önce kesildi (45–83 ms).
- **Filtre:** Yalnızca ölçülen belirgin alt-frekans uğultusu olan setlerde 70 Hz 2. terfi Butterworth high-pass uygulandı (kuka ve oltu için gerekmedi, HPF uygulanmadı). **Low-pass uygulanmadı.**
- **Normalizasyon:** Her sette, OGG'den geri decode edilen en yüksek tepe **yaklaşık −3 dBFS** olacak şekilde toplu ölçeklendi; darbeler arasındaki doğal şiddet farkları korundu. Kodlayıcı (Vorbis) tepe oynamasını dengelemek için öldekleme iterasyonla seçildi.
- **DC offset:** Her klipte ortalama çıkarıldı; ölçülen |DC| en büyük değeri 0.000158 (%0.016).
- **Kırpma:** Tüm 43 klipte kırpılmış örnek sayısı **0**; ham kaynaklardaki birkaç sınır örneği −3 dBFS'e indirme sonrası kırpma oluşturmuyor.
- Yeniden üretim: `python3 tools/process_real_sounds.py --sources <ham_klasör> --out app/src/main/res/raw --metrics <json> --markdown <md>` (Python 3 standart kütüphanesi + `ffmpeg`).

## Set Bazında Özet

| Set | Klip | Süre aralığı (ms) | Tepe aralığı (dBFS) | En yüksek tepe (dBFS) | RMS aralığı (dBFS) | Maks. DC | Kırpılan toplam | Spektral merkez aralığı (Hz) | Ort. merkez (Hz) | Boyut (KB) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| **kuka** | 8 | 86.3–119.3 | -5.73 … -2.98 | -2.98 | -28.54 … -26.81 | 0.000007 | 0 | 6259.8–7093.5 | 6628.9 | 41.2 |
| **kehribar** | 8 | 57.3–108.0 | -5.45 … -3.26 | -3.26 | -27.80 … -23.43 | 0.000158 | 0 | 2610.7–4082.9 | 3428.0 | 37.8 |
| **inci** | 8 | 57.3–76.0 | -11.51 … -2.97 | -2.97 | -37.07 … -27.98 | 0.000009 | 0 | 7741.2–9381.9 | 8697.1 | 37.2 |
| **oltu** | 8 | 45.3–83.3 | -10.36 … -3.04 | -3.04 | -31.08 … -26.75 | 0.000085 | 0 | 2012.1–3074.2 | 2605.6 | 37.6 |
| **yesim** | 8 | 69.3–216.3 | -4.69 … -2.94 | -2.94 | -24.89 … -23.36 | 0.000104 | 0 | 1974.3–3036.1 | 2455.6 | 44.4 |
| **durak** | 3 | 57.3–60.3 | -5.84 … -2.88 | -2.88 | -22.18 … -20.42 | 0.000100 | 0 | 3006.9–3602.2 | 3343.7 | 14.0 |
| **Toplam** | **43** | 45.3–216.3 | — | — | — | — | **0** | — | — | **212.2** |

## Klip Bazında Ölçümler (43 Klip)

Ölçümler nihai OGG dosyalarının 48 kHz mono PCM'e decode edilmesiyle alındı. Spektral merkez, tüm klip üzerinde Hann pencereli ve büyüklük ağırlıklı FFT ile hesaplandı.

| Dosya | Kaynak / vuruş | Süre (ms) | Peak (dBFS) | RMS (dBFS) | DC offset | Kırpılan örnek | Spektral merkez (Hz) | HPF |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| `bead_kuka_0.ogg` | 855313 @ 0.112s | 101.3 | -3.21 | -27.74 | -0.000002 | 0 | 7093.5 | — |
| `bead_kuka_1.ogg` | 855313 @ 0.609s | 119.3 | -4.02 | -28.01 | +0.000002 | 0 | 6587.3 | — |
| `bead_kuka_2.ogg` | 855313 @ 1.113s | 112.3 | -4.75 | -27.63 | +0.000006 | 0 | 6674.5 | — |
| `bead_kuka_3.ogg` | 855313 @ 1.618s | 110.3 | -5.73 | -27.56 | -0.000005 | 0 | 6493.9 | — |
| `bead_kuka_4.ogg` | 855313 @ 2.119s | 112.3 | -5.71 | -28.54 | +0.000004 | 0 | 6543.2 | — |
| `bead_kuka_5.ogg` | 855313 @ 2.618s | 86.3 | -3.81 | -27.59 | +0.000003 | 0 | 6259.8 | — |
| `bead_kuka_6.ogg` | 855313 @ 3.112s | 92.3 | -2.98 | -28.16 | -0.000007 | 0 | 6719.7 | — |
| `bead_kuka_7.ogg` | 855313 @ 3.623s | 108.3 | -3.33 | -26.81 | -0.000007 | 0 | 6659.7 | — |
| `bead_kehribar_0.ogg` | 383863 @ 6.783s | 108.0 | -4.00 | -25.79 | -0.000027 | 0 | 3048.6 | 70 Hz |
| `bead_kehribar_1.ogg` | 383863 @ 8.414s | 70.3 | -3.26 | -26.67 | -0.000069 | 0 | 4082.9 | 70 Hz |
| `bead_kehribar_2.ogg` | 383863 @ 13.400s | 105.3 | -5.09 | -27.18 | -0.000032 | 0 | 2610.7 | 70 Hz |
| `bead_kehribar_3.ogg` | 383863 @ 16.319s | 69.3 | -5.17 | -26.98 | -0.000056 | 0 | 3460.3 | 70 Hz |
| `bead_kehribar_4.ogg` | 383863 @ 16.683s | 72.3 | -3.39 | -23.43 | +0.000111 | 0 | 3195.0 | 70 Hz |
| `bead_kehribar_5.ogg` | 383863 @ 17.900s | 81.3 | -5.45 | -26.17 | +0.000075 | 0 | 3692.6 | 70 Hz |
| `bead_kehribar_6.ogg` | 383863 @ 22.183s | 57.3 | -5.20 | -26.04 | -0.000042 | 0 | 3729.1 | 70 Hz |
| `bead_kehribar_7.ogg` | 383863 @ 24.177s | 72.3 | -5.05 | -27.80 | +0.000158 | 0 | 3604.6 | 70 Hz |
| `bead_inci_0.ogg` | 347928 @ 1.976s | 57.3 | -9.15 | -32.87 | -0.000009 | 0 | 7741.2 | 70 Hz |
| `bead_inci_1.ogg` | 347928 @ 2.634s | 57.3 | -10.66 | -34.69 | -0.000000 | 0 | 8078.1 | 70 Hz |
| `bead_inci_2.ogg` | 347928 @ 3.297s | 76.0 | -7.30 | -31.28 | +0.000004 | 0 | 8834.5 | 70 Hz |
| `bead_inci_3.ogg` | 347928 @ 3.918s | 62.3 | -2.97 | -27.98 | +0.000006 | 0 | 9381.9 | 70 Hz |
| `bead_inci_4.ogg` | 347928 @ 4.404s | 57.3 | -4.50 | -29.59 | +0.000002 | 0 | 8851.2 | 70 Hz |
| `bead_inci_5.ogg` | 347928 @ 5.807s | 57.3 | -5.70 | -31.55 | +0.000001 | 0 | 8714.3 | 70 Hz |
| `bead_inci_6.ogg` | 347928 @ 6.178s | 57.3 | -11.51 | -37.07 | +0.000006 | 0 | 8832.1 | 70 Hz |
| `bead_inci_7.ogg` | 347928 @ 6.585s | 57.3 | -8.57 | -32.47 | +0.000001 | 0 | 9143.4 | 70 Hz |
| `bead_oltu_0.ogg` | 593486 @ 0.910s | 45.3 | -7.00 | -27.22 | +0.000034 | 0 | 2529.2 | — |
| `bead_oltu_1.ogg` | 593486 @ 3.080s | 49.3 | -8.67 | -29.12 | +0.000042 | 0 | 2012.1 | — |
| `bead_oltu_2.ogg` | 593486 @ 3.923s | 53.3 | -10.36 | -31.08 | -0.000010 | 0 | 2122.3 | — |
| `bead_oltu_3.ogg` | 593486 @ 5.266s | 74.3 | -5.55 | -27.43 | +0.000015 | 0 | 2533.5 | — |
| `bead_oltu_4.ogg` | 593486 @ 6.535s | 46.3 | -6.92 | -27.05 | +0.000070 | 0 | 2820.6 | — |
| `bead_oltu_5.ogg` | 593486 @ 7.995s | 81.3 | -5.55 | -29.26 | +0.000085 | 0 | 3074.2 | — |
| `bead_oltu_6.ogg` | 593486 @ 9.004s | 83.3 | -3.04 | -26.75 | -0.000018 | 0 | 2680.3 | — |
| `bead_oltu_7.ogg` | 593486 @ 10.256s | 61.3 | -4.79 | -27.48 | -0.000030 | 0 | 3072.4 | — |
| `bead_yesim_0.ogg` | 858891 @ 2.517s | 186.3 | -2.94 | -23.36 | +0.000015 | 0 | 2558.8 | 70 Hz |
| `bead_yesim_1.ogg` | 858891 @ 4.599s | 69.3 | -4.69 | -24.01 | +0.000104 | 0 | 2859.7 | 70 Hz |
| `bead_yesim_2.ogg` | 858891 @ 5.281s | 129.3 | -3.69 | -24.89 | -0.000003 | 0 | 2171.0 | 70 Hz |
| `bead_yesim_3.ogg` | 858891 @ 6.303s | 160.3 | -3.54 | -23.65 | -0.000012 | 0 | 2299.9 | 70 Hz |
| `bead_yesim_4.ogg` | 858891 @ 9.459s | 216.3 | -3.19 | -24.01 | +0.000028 | 0 | 3036.1 | 70 Hz |
| `bead_yesim_5.ogg` | 858891 @ 11.372s | 175.3 | -3.31 | -24.69 | +0.000005 | 0 | 2392.6 | 70 Hz |
| `bead_yesim_6.ogg` | 858891 @ 13.448s | 149.3 | -3.38 | -24.43 | +0.000006 | 0 | 1974.3 | 70 Hz |
| `bead_yesim_7.ogg` | 858891 @ 17.010s | 177.3 | -4.28 | -24.35 | +0.000013 | 0 | 2352.5 | 70 Hz |
| `durak_hit_0.ogg` | 450874 @ 1.699s | 60.3 | -5.84 | -21.85 | -0.000059 | 0 | 3006.9 | 70 Hz |
| `durak_hit_1.ogg` | 450874 @ 2.481s | 57.3 | -5.19 | -22.18 | -0.000011 | 0 | 3602.2 | 70 Hz |
| `durak_hit_2.ogg` | 450874 @ 4.028s | 59.3 | -2.88 | -20.42 | -0.000100 | 0 | 3421.9 | 70 Hz |

Toplam `app/src/main/res/raw/*.ogg` boyutu: **217271 bayt (~212.2 KB)**.

## Cihazda Dinleme Notu

Bu ortamda kulakla dinleme yapılamadı; klipler dalga formu, zarf, süre, tepe/RMS, DC, kırpma ve spektral merkez ölçümleriyle doğrulandı. Özellikle İnci seti parlak (ort. ~8,7 kHz) ve diğerlerinden ayrışıyor; Oltu kısa/tok (~2,0–3,1 kHz), Yeşim daha dolgun ve uzun sönümlü (~2,0–3,0 kHz), Kehribar sıcak plastik tık (~2,6–4,1 kHz), Kuka kuru ahşap tık (~6,3–7,1 kHz), Durak ise kısa metal vurgu (~3,0–3,6 kHz). Cihaz hoparlöründe ve kulaklıkta malzemeler arası ayrımın, durak vurgusunun ve hızlı çekimde üst üste binmelerin (SoundPool `maxStreams = 4`) kulakla son bir kez kontrol edilmesi önerilir.

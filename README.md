# Tesbik

Fizik tabanlı, yüksek kontrastlı, çevrimdışı Native Android tesbih uygulaması (`com.lyldz.tesbik`).

## İndirme

Güncel sürüm (`v0.2.0`) ve imzalı APK: [github.com/lyldz/tesbik/releases/latest](https://github.com/lyldz/tesbik/releases/latest)

Yeni etiketli sürümlerde APK ile birlikte `app-release.apk.sha256` doğrulama dosyası da yayınlanır.

## Özellikler

- Fizik tabanlı 3B tesbih: ağırlıklı boncuklar, merkez ip ve doğal hareket
- 8 malzeme teması: Sıkma Kehribar, Doğal İnci, Oltu Taşı, Kuka Ağacı, Zümrüt Yeşim, Ateş Kehribar, Firuze, Abanoz Ağacı
- 3 tane kesimi: Küre, Arpa Kesim, Kapsül (Beyzi) Kesim
- 33 / 99 / 100 modları; 100 modunda 33 / 66 / 99 durak halkaları
- 6 hazır zikir (Estağfirullah, Sübhanallah, Elhamdülillah, Allahu Ekber, Salavat, Lâ ilâhe illallah) ve özel zikir ekleme/silme
- Arapça hat (varsayılan açık, ayarlardan kapatılabilir)
- 8 malzeme + durak için CC0 gerçek kayıt tabanlı tık-tak sesler (yeni 3 malzeme mevcut CC0 kliplerini paylaşır) ve titreşim geri bildirimi
- Hedef tamamlanınca durak titreşimiyle yeni tura geçiş ve günlük toplam
- Tamamen çevrimdışı çalışma

## Sesler

Tüm sesler (`app/src/main/res/raw/`, 43 mono OGG klip) **CC0 (Creative Commons 0)** lisanslı gerçek Freesound kayıtlarından üretilir: her malzeme için 8 farklı tekil darbe, 33/66/99 durak ve tur geçişi için 3 metal vurgu. Oynatma `SoundPool` (`maxStreams = 4`, normal tık `priority = 1`, durak `priority = 2`) ile yapılır; `BeadSampleSelector` her sette karıştırılmış sıra (peş peşe aynı klip yok), ±%2 perde ve hıza bağlı ses seviyesi uygular. Kaynak URL'leri, CC0 doğrulaması, işleme kuralları ve klip ölçümleri [SOUNDS_SOURCES.md](SOUNDS_SOURCES.md) dosyasındadır; ham Freesound önizlemeleri repoya eklenmez, `tools/process_real_sounds.py` ile yeniden üretilebilir. Kaynaklar gerçek CC0 malzeme/Foley yer tutucularıdır; istenirse aynı dosya adlarıyla gerçek tesbih kayıtlarıyla değiştirilebilir.

## Gizlilik

`INTERNET` izni yoktur. Uygulama yalnızca `VIBRATE` iznini kullanır; tüm ayarlar ve sayaç verileri cihazda (DataStore) saklanır. Reklam, hesap ve izleme yoktur.

## Derleme ve Test

Gereksinimler: JDK 17 ve Android SDK (API 35).

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
```

- Birim testleri: `app/src/test/java/com/lyldz/tesbik/physics/TesbihPhysicsEngineTest.kt`, `app/src/test/java/com/lyldz/tesbik/audio/BeadSampleSelectorTest.kt`
- Debug APK: `app/build/outputs/apk/debug/app-debug.apk`
- CI: `.github/workflows/ci.yml` her dal ve PR'da test, lint ve debug derlemesini çalıştırır.
- Release: `v*` etiketiyle `.github/workflows/release.yml` imzalı R8 APK ve `.sha256` özetini yayınlar; imza bilgileri GitHub Secrets'tan gelir.

## Teknoloji

Kotlin · Jetpack Compose · Material 3 · DataStore · minSdk 26 · targetSdk 35

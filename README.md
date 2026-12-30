# Rasıt

Sade, reklamsız, Türkçe hava durumu uygulaması (`com.lyldz.rasit`).

- **Hedef:** Android 17 (API 37), en düşük Android 12+ (API 31)
- **Arayüz:** Jetpack Compose, Material 3 Expressive, edge-to-edge, adaptif yerleşim, Predictive Back
- **Tema:** Arduaz & Taş (açık `#F5F4EF` / vurgu `#285875`; saf OLED koyu `#000000` / vurgu `#6BA4C8`)
- **Logo:** C — Sakin Ufuk (vektör uyarlanabilir ve tek renk temalı simge)
- **Veri Kaynağı:** Open-Meteo (ECMWF / ICON, hava kalitesi & polen — değiştirilebilir `WeatherDataSource` arayüzüyle)
- **Veri Sunucusu:** Varsayılan olarak Open-Meteo genel API'si (`api.open-meteo.com`); kendi Open-Meteo uyumlu HTTPS sunucunuz Ayarlar'da isteğe bağlı **Özel** seçeneğiyle girilebilir
- **Yağış Radarı:** MapLibre + RainViewer (son 2 saat, Zoom 7, Universal Blue; değiştirilebilir `RadarTileSource`)
- **Şehir Arama:** Uygulama içi gömülü Türkiye 81 il + önemli ilçeler (`assets/tr_cities.json`) + yabancı şehirler için harici Open-Meteo Geocoding
- **Widget & Bildirim:** Glance widget (küçük + orta), saatte 1 WorkManager yenileme, yağmur/şiddetli hava bildirimi
- **Canlı Bildirim:** İsteğe bağlı, Android 16+ Canlı Güncellemeler (`Notification.ProgressStyle`, `requestPromotedOngoing`, `shortCriticalText`) ve HyperOS 3 HyperIsland uyumlu sürekli hava durumu bildirimi
- **Uygulama İçi Güncelleyici:** GitHub Releases (`lyldz/rasit`) üzerinden sürüm denetimi, SHA-256 (varsa) + imza doğrulamalı indirme, ilerleme/iptal ve FileProvider kurulum akışı

## İndirme / Kurulum

- Güncel sürümü [GitHub Releases](https://github.com/lyldz/rasit/releases/latest) sayfasından indirebilirsiniz: `app-arm64-v8a-release.apk` (64-bit ARM), `app-armeabi-v7a-release.apk` (32-bit ARM) veya tüm ABI'lar için `app-universal-release.apk` ve ilgili `.sha256` dosyası.
- **Sürüm geçişi notu:** `v0.1.0` ve `v0.1.1` debug imzalı sürümlerden normal imzalı sürüme (`v0.1.2` ve sonrası) geçerken imza farkı nedeniyle uygulamayı **bir kez kaldırıp** yeni APK'yı yeniden kurmanız gerekir. Sonraki güncellemeler uygulama içi güncelleyiciyle yapılabilir.

## Derleme ve Test

Ortamda JDK 17+ (JDK 21) ve Android SDK (`ANDROID_HOME`) gerekir. Proje Gradle 9.9.4 wrapper'ı ve AGP 9.5.3 kullanır.

```bash
./gradlew testDebugUnitTest assembleDebug
./gradlew assembleRelease
```

- **SDK sürümleri:** `compileSdk` = API 37.1 (`release(37) { minorApiLevel = 1 }`), `targetSdk` = 37, `minSdk` = 31.
  Android 17 platformu SDK deposunda `platforms;android-37` adıyla yer almaz; `platforms;android-37.0`, `37.1` ve `37.2` olarak dağıtılır. Bu nedenle derleme, kurulu olan `platforms;android-37.1` üzerinden yapılır.
- **Release:** `isMinifyEnabled = true`, `isShrinkResources = true` (R8). Yerel derlemede imzalama anahtarı yoksa çıktı imzasız APK'dır. İmzalama için `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` ortam değişkenleri kullanılabilir.
- **İmzalı release akışı:** `v*` etiketi push edildiğinde `.github/workflows/release.yml` çalışır; JDK 21 ve Android 37.1 SDK ile `assembleRelease` derler, ABI split varyantlarının (`app-arm64-v8a-release.apk`, `app-armeabi-v7a-release.apk`, `app-universal-release.apk`) her biri için `apksigner` (sertifika DN + SHA-256) ve `aapt2` (paket adı, `versionName`, `versionCode`, debuggable değil) doğrulaması yapar, ayrı `.sha256` dosyalarını üretir ve tüm APK + `.sha256` dosyalarını normal (ön sürüm olmayan) GitHub Release olarak yayınlar. Gerekli GitHub Secrets: `KEYSTORE_B64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

## Mimari (özet)

- `data/model`: `WeatherDataSource`, `GeocodingDataSource`, `RadarTileSource` sözleşmeleri, modeller ve ayarlar.
- `data/weather`: Open-Meteo uç noktaları, HTTP istemcisi, JSON ayrıştırıcıları (`OpenMeteoParser`, `RainViewerParser`).
- `data/geocoding` + `data/cities`: hibrit şehir arama; gömülü Türkiye listesi Türkçe karakter duyarsız normalize edilir.
- `data/local` + `data/cache`: DataStore tabanlı ayarlar, kayıtlı şehirler, sıralama ve JSON önbellek (çevrimdışı öncelikli).
- `data/repository`: önce önbelleği gösterip ağdan tazeleyen `WeatherRepository`.
- `alerts` + `work`: eşik değerlendirme (yağmur/şiddetli hava, spam koruması), bildirim kanalı, saatte 1 yenileme.
- `alerts/LiveWeather*`: canlı hava durumu içeriği ve Android 16+ / HyperOS 3 bildirimi (API < 36 sessiz sürekli yedek).
- `data/Updater.kt`: yalnızca HTTPS + GitHub allowlist + yönlendirme doğrulamasıyla güncelleme denetimi/indirme/kurulum.
- `widget`: iki boy Glance widget'ı (küçük ve orta).
- `ui`: Compose ekranları (Ana Ekran, Yağış Radarı, Şehirler, Ayarlar), Arduaz & Taş teması, Canvas hava ikonları ve yağış grafiği.

## Bilinen Sınırlar

- **Glance tabular-nums:** Glance 1.1.1 `TextStyle` doğrudan `fontFeatureSettings` sunmadığı için widget'lardaki sayısal metinler kaymayan rakamlar sağlamak üzere monospace aile ile çizilir.
- **RainViewer:** Kamu API'si kişisel kullanım içindir (ticari kullanım kapalı); kaynak atfı radar ekranında ve Ayarlar'da gösterilir.
- **Radar altlığı:** Açık temada OpenFreeMap `positron`, koyu temada OpenFreeMap `dark` stilini kullanır.
- **Release boyutu:** APK'nın büyük kısmı MapLibre'nin yerel kütüphaneleridir; ABI split sayesinde `arm64-v8a` ve `armeabi-v7a` APK'ları yalnızca kendi mimarilerini içerir, universal APK tüm ABI'ları korur.
- **Emülatör:** Geliştirme sunucusunda KVM bulunmadığından emülatörde çalıştırma doğrulaması yapılmamıştır; birim testleri ve derleme doğrulanmıştır.

# Rasıt

Sade, reklamsız, takipsiz, Türkçe hava durumu uygulaması (`com.lyldz.rasit`).

> **Rasıt** — gökyüzünü sade bir dille okuyan, sakin bir rasat defteri.

- **Hedef:** Android 17 (API 37), en düşük Android 12+ (API 31)
- **Arayüz:** Jetpack Compose, Material 3 Expressive, edge-to-edge, adaptif yerleşim, Predictive Back
- **Tema:** Arduaz & Taş (açık `#F5F4EF` / yüzey `#E6E4DC` / vurgu `#285875` / uyarı `#9A4D0D`; saf OLED koyu `#000000` / yüzey `#101214` / vurgu `#6BA4C8` / uyarı `#E59B4C`; `tabular-nums`, WCAG AA+)
- **Logo:** C — Sakin Ufuk (vektör uyarlanabilir ve tek renk temalı simge)
- **Veri Kaynağı:** Open-Meteo (ECMWF / ICON, hava kalitesi & polen — değiştirilebilir `WeatherDataSource` arayüzüyle)
- **Veri Sunucusu:** Varsayılan olarak Open-Meteo genel API'si (`api.open-meteo.com`); kendi Open-Meteo uyumlu HTTPS sunucunuz Ayarlar'da **Kendi Sunucu** seçeneğiyle girilebilir
- **Yağış Radarı:** MapLibre + RainViewer (son 2 saat, zoom 7; değiştirilebilir `RadarTileSource`)
- **Şehir Arama:** Uygulama içi gömülü Türkiye 81 il + ilçeler (`assets/tr_cities.json`) + yabancı şehirler için Open-Meteo Geocoding (kendi sunucunuzda `/v1/search` yoksa genel Open-Meteo'ya düşer; kapatılabilir)
- **Widget & Bildirim:** Üç Glance widget'ı (küçük, orta, 4×2 saatlik eğri), saatte 1 WorkManager yenileme, 15 dakikalık yağış verisiyle ortak sinyalden üretilen yağmur/şiddetli hava uyarıları
- **Canlı Bildirim:** İsteğe bağlı, Android 16+ Canlı Güncellemeler (`Notification.ProgressStyle`, `requestPromotedOngoing`, `shortCriticalText`) ve HyperOS 3 uyumlu sürekli hava durumu bildirimi
- **Uygulama İçi Güncelleyici:** GitHub Releases (`lyldz/rasit`) üzerinden sürüm denetimi, SHA-256 + imza doğrulamalı indirme, ilerleme/iptal ve FileProvider kurulum akışı

## v0.2.0 — Öne Çıkanlar

- **İlk açılış karşılaması:** Rasıt'ın ne vaat ettiğini anlatan, uygulama içinde çizilmiş illüstrasyonlarla 4 sayfalık tanıtım; **konum, bildirim ve pil** izinleri gerekçeleriyle istenir, istenmezse atlanabilir. Ayarlar → **Tanıtımı yeniden gör** ile tekrar açılır.
- **"Şimdi ne olacak?" şeridi:** Ana ekranda Hero'nun hemen altında; 15 dakikalık yağış, fırtına, don/kırağı, yüksek UV, kötü hava kalitesi veya belirgin polen varsa tek satır belirir. Dokununca Radar, hava kalitesi, UV detayı veya uyarı listesi açılır. Veri yoksa yer kaplamaz.
- **Yeni ana ekran düzeni:** Şimdi → önümüzdeki 2 saat → 24 saat → 10 gün. Saatlik tahmin ilk ekranda; metrikler, gün ışığı yayı ve hava kalitesi altında. Hero, %200 yazı tipinde de taşmaz.
- **Hava kalitesi ve polen kartı:** Kompakt AQI + baskın polen özeti; dokununca kirletici ve polen kırılımı, veri zamanı ve kaynak atfı içeren detay sayfası açılır. Polen "veri yok" ile "ölçüm düşük" ayrılır.
- **Çoklu şehir:** Kayıtlı şehirler arasında yatay kaydırma ve nokta göstergesi; Şehirler ekranında her şehir için sıcaklık, ikon ve gün içi en düşük/en yüksek değerler **tek batch sorgusuyla** çekilir, önbelleklenir.
- **Düne göre:** Günlük tahminde dünle karşılaştırma ("Düne göre 3° daha sıcak" / "Dünle aynı").
- **Kendi Sunucu deneyimi:** "Kendi Sunucu" kartı, URL hatırlama, **Bağlantıyı test et** (Tailscale/DNS/TLS/HTTP ayrımı + gecikme), soğuk başlatmaya dayanıklı zaman aşımı + otomatik bir kez yeniden deneme, "Sunucu ısınıyor" durumu ve yabancı şehir aramasında genel Open-Meteo fallback'i.
- **Daha hafif ve hızlı:** `past_hours` kaynaklı şişkin tahmin isteği kaldırıldı (`past_days=1`): kendi sunucuda istek ~397 KB → ~50 KB, sıcak yanıt ~2,4 sn → ~0,24 sn.
- **Tutarlılık ve hata düzeltmeleri:** Canlı bildirimde eski şehir/geçmiş geri sayım, AQI hatasında önceki değerin korunması, bildirimlerin ortak sinyalden üretilmesi, şehir bazlı uyarı imzası, 429/timeout ayrımı, %200 font ve TalkBack iyileştirmeleri, SLEET/kar sağanağı ikon eşlemeleri.
- **Lisans ve gizlilik:** MIT (`LICENSE`); izleyici yok, hesap yok, reklam yok — ayrıntılar [`PRIVACY.md`](PRIVACY.md).

## İndirme / Kurulum

- Güncel sürümü [GitHub Releases](https://github.com/lyldz/rasit/releases/latest) sayfasından indirebilirsiniz: `app-arm64-v8a-release.apk` (64-bit ARM), `app-armeabi-v7a-release.apk` (32-bit ARM) veya tüm ABI'lar için `app-universal-release.apk` ve ilgili `.sha256` dosyası.
- **Sürüm geçişi notu:** `v0.1.0` ve `v0.1.1` debug imzalı sürümlerden normal imzalı sürüme (`v0.1.2` ve sonrası) geçerken imza farkı nedeniyle uygulamayı **bir kez kaldırıp** yeni APK'yı yeniden kurmanız gerekir. Sonraki güncellemeler uygulama içi güncelleyiciyle yapılabilir.
- **İlk açılış:** Kısa tanıtım ve izin adımları gösterilir. Konum, bildirim ve pil izinleri isteğe bağlıdır; atlayabilirsiniz. GPS konumuyla başlamak için "Konumumu kullan", kendi şehrinizi seçmek için Şehirler sekmesini kullanabilirsiniz.

## Kendi Sunucunuzu Kullanma

Rasıt, Open-Meteo uyumlu kendi HTTPS sunucunuzla çalışabilir (ör. Tailscale üzerinden:

1. Sunucunuzu Open-Meteo uyumlu (`/v1/forecast`, `/v1/air-quality`) ve **HTTPS** olarak yayınlayın (ör. `https://sunucu.tailnet.ts.net:8445`).
2. Ayarlar → **Veri sunucusu** → **Kendi Sunucu**'yu seçip adresi kaydedin.
3. **Bağlantıyı test et** ile erişimi (Tailscale/DNS/TLS/HTTP) ve gecikmeyi ölçün.
4. Telefonda Tailscale (veya VPN) açık olmalıdır; kapalıysa uygulama "Kendi sunucunuza ulaşılamadı" mesajı ve Ayarlar kısayolu gösterir.

Notlar:
- Kendi sunucunuzun ilk (soğuk) yanıtı 1–2 dakikayı bulabilir. Rasıt kendi sunucuda 120 sn okuma zaman aşımı + bir kez otomatik yeniden deneme kullanır; önbellek varsa eski veriyi gösterip arka planda günceller.
- Open-Meteo'nun kendi dağıtımında `/v1/search` (geocoding) yoktur. Rasıt yabancı şehir aramasını varsayılan olarak genel Open-Meteo Geocoding'e gönderir; Ayarlar'dan kapatabilir veya kendi geocoding adresinizi girebilirsiniz.
- Uygulama yalnız HTTPS kabul eder; `http://127.0.0.1:8188` gibi yerel HTTP adresleri cihazdan kullanılamaz.
- Genel Open-Meteo API'si ticari olmayan kullanım içindir (CC BY 4.0 atıf, günlük istek sınırı). Ticari dağıtım düşünüyorsanız kendi sunucunuz veya Open-Meteo'nun ticari planı uygundur.

## Derleme ve Test

Ortamda JDK 21 ve Android SDK (`ANDROID_HOME`) gerekir. Proje Gradle 9.9.4 wrapper'ı ve AGP 9.5.3 kullanır.

```bash
./gradlew testDebugUnitTest assembleDebug
./gradlew verifyRoborazziDebug
./gradlew assembleRelease
```

- **SDK sürümleri:** `compileSdk` = API 37.1 (`release(37) { minorApiLevel = 1 }`), `targetSdk` = 37, `minSdk` = 31.
  Android 17 platformu SDK deposunda `platforms;android-37` adıyla yer almaz; `platforms;android-37.0`, `37.1` ve `37.2` olarak dağıtılır. Bu nedenle derleme, kurulu olan `platforms;android-37.1` üzerinden yapılır.
- **Testler:** Saf Kotlin/JUnit birim testleri, Robolectric + Roborazzi ekran görüntüsü testleri (`HomeScreenshotTest`, %200 font ve onboarding), HTTP/ayrıştırıcı/uyarı/sunucu testleri.
- **Release:** `isMinifyEnabled = true`, `isShrinkResources = true` (R8). Yerel derlemede imzalama anahtarı yoksa çıktı imzasız APK'dır. İmzalama için `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` ortam değişkenleri kullanılabilir.
- **İmzalı release akışı:** `v*` etiketi push edildiğinde `.github/workflows/release.yml` çalışır; JDK 21 ve Android 37.1 SDK ile `assembleRelease` derler, ABI split varyantlarının (`app-arm64-v8a-release.apk`, `app-armeabi-v7a-release.apk`, `app-universal-release.apk`) her biri için `apksigner` (sertifika DN + SHA-256) ve `aapt2` (paket adı, `versionName`, `versionCode`, debuggable değil) doğrulaması yapar, ayrı `.sha256` dosyalarını üretir ve tüm APK + `.sha256` dosyalarını normal (ön sürüm olmayan) GitHub Release olarak yayınlar. Gerekli GitHub Secrets: `KEYSTORE_B64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

## Mimari (özet)

- `data/model`: `WeatherDataSource`, `CitySummaryDataSource`, `GeocodingDataSource`, `RadarTileSource` sözleşmeleri, `WeatherError` türleri, modeller ve ayarlar.
- `data/weather`: Open-Meteo uç noktaları (`past_days=1`, `minutely_15`, `models`), `HttpJsonClient` (HTTPS + yönlendirme allowlist, gövde sınırı, `Retry-After`/429, zaman aşımı ayrımı, iptal), `ServerProbe` (`OPTIONS` tabanlı bağlantı testi), JSON ayrıştırıcıları (`OpenMeteoParser`, `RainViewerParser`).
- `data/geocoding` + `data/cities`: hibrit şehir arama; gömülü Türkiye listesi Türkçe karakter duyarsız normalize edilir; sıralı uç nokta fallback'i.
- `data/local` + `data/cache`: DataStore tabanlı ayarlar (karşılama durumu dahil), kayıtlı şehirler, sıralama ve JSON önbellek (sürüm kontrollü, çevrimdışı öncelikli).
- `data/repository`: önce önbelleği gösterip ağdan tazeleyen `WeatherRepository`; AQI hatasında önceki değerin korunması; çoklu koordinat batch özetleri.
- `alerts` + `work`: ortak sinyal/şerit kararı (`collectSignals`, `bannerDecision`), eşik değerlendirme (minutely15 öncelikli yağış, şiddetli hava, şehir bazlı spam koruması), bildirim kanalı, saatte 1 yenileme.
- `alerts/LiveWeather*`: canlı hava durumu içeriği (cihaz saatine göre güvenli geri sayım) ve Android 16+ / HyperOS 3 bildirimi.
- `data/Updater.kt`: yalnızca HTTPS + GitHub allowlist + yönlendirme doğrulamasıyla güncelleme denetimi/indirme/kurulum.
- `widget`: üç Glance widget'ı (küçük, orta, 4×2 saatlik eğri).
- `ui`: Compose ekranları (Karşılama, Ana Ekran, Yağış Radarı, Şehirler, Ayarlar), Arduaz & Taş teması, Canvas hava ikonları, banner/uyarı ve hava kalitesi sayfaları, yağış grafiği.

## Bilinen Sınırlar

- **Cihaz doğrulaması:** Geliştirme sunucusunda KVM bulunmadığından emülatörde/fiziksel cihazda uçtan uca çalıştırma doğrulaması yapılmamıştır; birim testleri, Robolectric/Roborazzi ekran görüntüleri, lint ve derleme doğrulanmıştır. İzin akışı, widget render ve canlı bildirim adacığı telefonda bir kez denenmelidir.
- **Glance tabular-nums:** Glance 1.1.1 `TextStyle` doğrudan `fontFeatureSettings` sunmadığı için widget'lardaki sayısal metinler kaymayan rakamlar sağlamak üzere monospace aile ile çizilir.
- **RainViewer:** Kamu API'si kişisel kullanım içindir (ticari kullanım kapalı); kaynak atfı radar ekranında ve Ayarlar'da gösterilir. Modül değiştirilebilir tutulur.
- **Radar altlığı:** Açık temada OpenFreeMap `positron`, koyu temada OpenFreeMap `dark` stilini kullanır.
- **Tahmin modelleri:** `ECMWF` ve `ICON` seçildiğinde Open-Meteo `uv_index`/`visibility` alanları boş döner (model sınırı); UV kartı "veri yok" gösterir. `ICON` 10 günlük istekte ~7 gün veri sağlar.
- **`minutely_15`:** Bir radar nowcast'i değil, modelin 15 dakikalık türevidir; şerit ve geri sayım için ilk 2–6 saat anlamlıdır, yüzde mm'den türetilmez.
- **Geocoding:** Kendi sunucuda `/v1/search` olmadığından yabancı şehir araması genel Open-Meteo'ya gider (kapatılabilir); tamamen çevrimdışı arama için gömülü Türkiye listesi kullanılır.
- **Release boyutu:** APK'nın büyük kısmı MapLibre'nin yerel kütüphaneleridir; ABI split sayesinde `arm64-v8a` ve `armeabi-v7a` APK'ları yalnızca kendi mimarilerini içerir, universal APK tüm ABI'ları korur.

## Lisans

Uygulama kodu **MIT** lisanslıdır — bkz. [`LICENSE`](LICENSE). Hava verisi Open-Meteo (CC BY 4.0), radar görüntüleri RainViewer, harita OpenFreeMap/© OpenStreetMap katkıcıları; ayrıntılar [`PRIVACY.md`](PRIVACY.md) ve uygulama içi "Kaynaklar ve lisanslar" bölümündedir.

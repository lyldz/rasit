# Rasıt

Sade, reklamsız, Türkçe hava durumu uygulaması (`com.lyldz.rasit`).

- **Hedef:** Android 17 (API 37), en düşük Android 12+ (API 31)
- **Arayüz:** Jetpack Compose, Material 3 Expressive, adaptif yerleşim, Predictive Back
- **Tema:** Arduaz & Taş (açık `#F5F4EF` / vurgu `#285875`; OLED koyu `#000000` / vurgu `#6BA4C8`)
- **Logo:** C — Sakin Ufuk (vektör uyarlanabilir ve tek renk temalı simge)
- **Veri Kaynağı:** Open-Meteo (ECMWF / ICON, hava kalitesi & polen — değiştirilebilir `WeatherDataSource` arayüzüyle)
- **Yağış Radarı:** MapLibre + RainViewer (son 2 saat, Zoom 7, v1 kişisel kullanım; değiştirilebilir modül)
- **Şehir Arama:** Uygulama içi gömülü Türkiye il/ilçe listesi + yabancı şehirler için harici geocoding servisi
- **Widget & Bildirim:** Glance widget (2 boy), saatte 1 WorkManager yenileme, yağmur/şiddetli hava bildirimi

> Proje notları ve mimari kararlar: `/root/proje-hafiza/rasit.md`

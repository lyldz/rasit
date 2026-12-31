# Rasıt — Gizlilik ve Veri İlkeleri

Rasıt bir hesap açmanızı istemez, reklam göstermez, analitik/izleme (tracker) kullanmaz ve
cihazınızdaki kullanım verilerini toplamaz. Uygulamanın çalışması için gereken ağ istekleri
aşağıda açıkça listelenmiştir.

## Cihazda kalan veriler

- **Ayarlar** (tema, birimler, tahmin modeli, sunucu adresi, bildirim tercihleri, karşılama
  durumu), **kayıtlı şehirler** ve **hava durumu önbelleği** yalnızca cihazınızda, uygulamanın
  özel DataStore alanında saklanır. Uygulama verilerini temizlemek veya uygulamayı kaldırmak
  bu verileri siler.
- Android yedeklemesi kapalıdır (`allowBackup=false`); ayarlar ve önbellek bulut yedeğine
  gönderilmez.
- Sunucu parolaları/API anahtarları uygulamada tutulmaz; istekler yalnız HTTPS üzerinden
  yapılır.

## Ağ istekleri ve üçüncü taraflar

| Amaç | Adres | Gönderilen veri |
|---|---|---|
| Hava durumu, saatlik/günlük tahmin, 15 dk yağış, hava kalitesi/polen | Varsayılan: `api.open-meteo.com`, `air-quality-api.open-meteo.com` — veya Ayarlar'da girdiğiniz kendi Open-Meteo uyumlu HTTPS sunucunuz | Seçili şehrin enlem/boylamı, istenen alanlar, uygulama sürümü (`User-Agent: Rasit/x.y.z (Android)`) |
| Yabancı şehir arama | Varsayılan: `geocoding-api.open-meteo.com` — veya girdiğiniz özel geocoding adresi | Arama metni; kendi sunucunuzda `/v1/search` yoksa istek genel Open-Meteo'ya gider (Ayarlar'dan kapatılabilir) |
| Yağış radarı | RainViewer (`api.rainviewer.com`, `tilecache.rainviewer.com`) ve harita altlığı OpenFreeMap | Radar karo koordinatları; konum yalnız haritanın odağı için kullanılır |
| Güncelleme denetimi | `api.github.com` / `github.com` (`lyldz/rasit` Releases) | Yalnız uygulama sürümü; cihaz kimliği gönderilmez |
| Bağlantı testi (isteğe bağlı) | Ayarlar'da girdiğiniz sunucu adresi | `OPTIONS /v1/forecast` isteği; veri gönderilmez |

- **Konum:** Konum izni isteğe bağlıdır. Verildiğinde yalnız "Mevcut Konum" şehrini
  oluşturmak için cihazdan alınır; koordinatlar **yalnızca seçtiğiniz veri sunucusuna**
  gider. Arka planda konum takibi yapılmaz.
- **Kendi sunucunuz:** Kendi Open-Meteo sunucunuzu (ör. Tailscale üzerinden) seçtiğinizde
  hava durumu ve hava kalitesi istekleri doğrudan o sunucuya gider. Yabancı şehir araması
  ayrı bir geocoding adresi girilmedikçe genel Open-Meteo üzerinden yapılır.
- **Bildirimler ve canlı bildirim:** Yalnız cihazda üretilir; içerikleri hiçbir sunucuya
  gönderilmez.
- **Harita/radar:** Radar ekranı yalnız açıldığında RainViewer ve OpenFreeMap istekleri
  yapılır; bu sağlayıcıların kendi gizlilik ilkeleri geçerlidir.

## İzinler ve gerekçeleri

| İzin | Neden | Zorunlu mu? |
|---|---|---|
| `INTERNET` | Hava durumu, radar, güncelleme | Evet |
| `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION` | Bulunduğunuz yerin havasını göstermek | Hayır |
| `POST_NOTIFICATIONS` / `POST_PROMOTED_NOTIFICATIONS` | Yağmur/şiddetli hava uyarıları ve canlı bildirim | Hayır |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Arka plan yenilemesi ve canlı bildirimin kesintisiz çalışması (isteğe bağlı pil muafiyeti) | Hayır |
| `REQUEST_INSTALL_PACKAGES` | Uygulama içi güncelleyicinin indirdiği imzalı APK'yı kurabilmesi | Hayır |

İzinler ilk açılış karşılama akışında gerekçeleriyle istenir; istemezseniz atlayabilir ve
daha sonra Ayarlar'dan açabilirsiniz.

## Veri kaynakları ve lisanslar

- Hava durumu ve hava kalitesi verisi: [Open-Meteo](https://open-meteo.com) — CC BY 4.0.
- Radar görüntüleri: [RainViewer](https://www.rainviewer.com) — "Weather data by RainViewer".
- Harita: [OpenFreeMap](https://openfreemap.org) / © OpenStreetMap katkıcıları.
- Uygulama kodu: MIT (bkz. [LICENSE](LICENSE)); üçüncü taraf bileşenlerin lisansları
  kendi paketlerinde korunur.

## İletişim

Gizlilikle ilgili sorular için GitHub deposunda issue açabilirsiniz:
<https://github.com/lyldz/rasit/issues>.

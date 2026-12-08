# 📱 Remote Tablet Manager (Android + PHP Cloud / P2P)

![Remote Tablet Manager Mimari ve Genel Bakış](docs/screenshots/01_architecture_banner.png)

**Remote Tablet Manager**, bir Android akıllı telefondan (Yönetici / Controller) birden fazla Android tableti (İstemci / Agent) **canlı ekran görüntüsü**, **uzaktan dokunma ve kaydırma kontrolü**, **kararan ekranı uyandırma** ve **sistem/uygulama yönetimi** ile tek merkezden kontrol etmeyi sağlayan açık kaynaklı bir Android (Kotlin + Jetpack Compose) ve PHP projesidir.

---

## ✨ Temel Özellikler

* **Canlı Ekran Akışı (`MediaProjection`):** Tabletin ekranını gerçek zamanlı olarak yakalar ve yönetici telefona düşük gecikmeyle aktarır.
* **Uzaktan Dokunma & Hareket Enjeksiyonu (`AccessibilityService`):** Yönetici telefon ekranında yapılan tek dokunma (`TAP`), uzun basma (`LONG_PRESS`) ve sürükleme/kaydırma (`SWIPE`) hareketlerini tablet ekran çözünürlüğüne göre normalize ederek anında uygular.
* **Kararan / Kilitlenen Ekranı Uzaktan Uyandırma:** Tablet ekranı kapalı veya uykuda olduğunda `PowerManager.WakeLock` (`ACQUIRE_CAUSES_WAKEUP`) ve `WakeUpActivity` ile ekranı uzaktan açar ve kilit ekranını yukarı kaydırır.
* **Sistem ve Donanım Yönetimi:**
  * Uzaktan sistem tuşları: **Geri (`BACK`)**, **Ana Ekran (`HOME`)**, **Son Uygulamalar (`RECENTS`)**, **Bildirim Paneli (`NOTIFICATIONS`)** ve **Ekran Kilitleme (`LOCK_SCREEN`)**.
  * Uzaktan **Ses Seviyesi (%)** ve **Ekran Parlaklığı** kontrolü.
  * Tabletteki yüklü uygulamaları listeleme ve uzaktan istenilen uygulamayı başlatma.
* **Toplu Cihaz Yönetimi (Batch Commands):** Tek dokunuşla bağlı tüm tabletleri aynı anda uyandırma, ekranlarını kilitleme veya ana ekrana döndürme.
* **Kolay Sunucu Kurulumu (Standart PHP Hosting Uyumlu):** VPS veya karmaşık soket sunucuları gerektirmez; herhangi bir standart PHP webhost (cPanel / Plesk / LiteSpeed / Apache) üzerinde tek bir `api.php` dosyasıyla veritabanı kurulumuna ihtiyaç duymadan çalışır.

---

## 🖼️ Ekran Görüntüleri

| 1. Cihaz Yönetim Merkezi (Telefon) | 2. Canlı Ekran & Dokunmatik Kontrol | 3. Tablet İstemci & İzin Ekranı |
| :---: | :---: | :---: |
| ![Cihaz Yönetim Merkezi](docs/screenshots/02_controller_dashboard.png) | ![Canlı Ekran Kontrolü](docs/screenshots/03_live_remote_session.png) | ![Tablet İstemci Modu](docs/screenshots/04_tablet_agent_setup.png) |

---

## 🏗️ Proje Mimarisi

```text
├── app/
│   ├── src/main/
│   │   ├── AndroidManifest.xml
│   │   ├── java/com/remotetablet/manager/
│   │   │   ├── MainActivity.kt                        # Rol seçimi (Telefon Yönetici / Tablet İstemci) & Sunucu Ayarları
│   │   │   ├── agent/
│   │   │   │   ├── ScreenCaptureService.kt            # MediaProjection canlı ekran yakalama & komut döngüsü
│   │   │   │   ├── RemoteControlAccessibilityService.kt # Dokunma (Tap/Swipe) ve sistem tuşları enjeksiyonu
│   │   │   │   ├── SystemController.kt                # Ekran uyandırma, ses, parlaklık, uygulama başlatıcı
│   │   │   │   ├── WakeUpActivity.kt                  # Kilitli/kapalı ekranı donanımsal uyandırma aktivitesi
│   │   │   │   └── KioskDeviceAdminReceiver.kt        # Uzaktan ekran kilitleme (Device Admin)
│   │   │   ├── network/
│   │   │   │   ├── ApiClient.kt                       # HTTP/2 JSON istemcisi
│   │   │   │   └── Models.kt                          # Veri modelleri
│   │   │   ├── ui/
│   │   │   │   ├── ControllerDashboardScreen.kt       # Telefon: Çoklu tablet izleme ve toplu komut ekranı
│   │   │   │   ├── LiveRemoteSessionScreen.kt         # Telefon: Canlı ekran izleme ve dokunmatik yönetim
│   │   │   │   └── TabletAgentScreen.kt               # Tablet: İzin yönetimi ve ekran paylaşımı başlatıcı
│   │   │   └── webrtc/
│   │   │       └── WebRtcSessionManager.kt            # Doğrudan P2P soket ve bulut akış yöneticisi
├── server/
│   └── api.php                                        # Tek dosyalık PHP Backend (cPanel / Plesk uyumlu)
└── docs/
    └── screenshots/                                   # Uygulama ekran görüntüleri ve mimari şeması
```

---

## 🚀 Kurulum Kılavuzu

### 1. Sunucu (`server/api.php`) Kurulumu
1. `server/api.php` dosyasını açın ve `API_SECRET` sabitini kendi belirlediğiniz güçlü bir anahtarla değiştirin:
   ```php
   define('API_SECRET', 'YOUR_API_SECRET_KEY_HERE');
   ```
2. `api.php` dosyasını web sunucunuzda bir dizine yükleyin (örneğin: `https://your-domain.com/remote/api.php`).
3. Bulunduğu klasöre yazma izni (`writable`) olması yeterlidir; cihaz durumlarını ve ekran karelerini otomatik olarak yönetir.

### 2. Android Uygulamasını Derleme
1. Projeyi klonlayın ve ana dizinde `local.properties.example` dosyasını `local.properties` olarak kopyalayıp kendi Android SDK yolunuzu belirtin:
   ```properties
   sdk.dir=/path/to/Android/Sdk
   ```
2. APK dosyasını derleyin:
   ```bash
   ./gradlew assembleDebug
   ```
3. Üretilen APK'yı hem **Yönetici Telefonunuza** hem de **Yönetilecek Tabletlere** kurun.

### 3. Cihaz Yapılandırması
* **Tablette:** Uygulamayı açıp `API URL` ve `API_SECRET` bilgilerini girin, **"Tablet (İstemci)"** rolünü seçin. Ekrandaki izin adımlarını (Erişilebilirlik, Üstte Gösterme, Cihaz Yöneticisi, Parlaklık) onaylayıp **"5. Ekran Paylaşımını Başlat"** butonuna basın.
* **Telefonda:** Uygulamayı açıp aynı `API URL` ve `API_SECRET` bilgilerini girin, **"Telefon (Yönetici)"** rolünü seçin. Listelenen tabletlerden herhangi birine **"Canlı Bağlan"** diyerek uzaktan yönetimi başlatın.

---

## 📄 Lisans
Bu proje tamamen açık kaynaklıdır ve [MIT Lisansı](LICENSE) altında paylaşılmıştır. Eğitim, kişisel projeler ve kurumsal iç saha cihaz yönetimi sistemlerinde özgürce kullanılabilir, değiştirilebilir ve geliştirilebilir.

![LabSync • Çevrimdışı laboratuvar envanteri](docs/labsync.svg)

<p align="center">
  <a href="#hizli-baslangic">Hızlı başlangıç</a> &nbsp;·&nbsp;
  <a href="#demo">Demo</a> &nbsp;·&nbsp;
  <a href="#mimari">Mimari</a> &nbsp;·&nbsp;
  <a href="#testler">Testler</a>
</p>

**LabSync**, laboratuvardaki ekipmanların kimde olduğunu ve sarf malzemelerinden kaç adet kaldığını takip eden bir Android uygulamasıdır. İlk kurulumdan sonra tablet bağlantısını kaybetse bile görevli QR kodu okutabilir, ödünç ve iade işlemlerini kaydedebilir, stok ekleyebilir veya tüketim bildirebilir.

| Android | Yerel kayıt | Senkronizasyon | Testler |
|:---:|:---:|:---:|:---:|
| Kotlin · API 24+ | SQLite | HTTP · JSON | 28 senaryo · 446 sonuç |

## İki tablet aynı ekipmanı verirse

T1 ve T2 çevrimdışıyken aynı kartı farklı kullanıcılara teslim eder. İki işlemin de mantıksal saati 1 olsun.

| Adım | Ekipmanın sunucudaki durumu |
| --- | --- |
| T2 önce bağlanır | Sunucu T2’nin kaydını kabul eder. |
| T1 daha sonra bağlanır | Saatler eşit olduğu için cihaz numarası küçük olan T1 öne geçer. Sunucu T2’nin kaydını geri alır. |
| T2 tekrar eşitlenir | Görevli işlem kimliğini ve `ZATEN_ODUNCTE` uyarısını görür. |

Bu sıralama sayesinde aynı işlem kümesi, tabletlerin bağlanma sırası değişse de aynı sonucu üretir.

<a id="hizli-baslangic"></a>
## Hızlı başlangıç

**Gerekenler** · Android Studio, Android SDK 35 ve JDK 17 veya 21. İlk Gradle derlemesi bağımlılıkları indirir. Test betikleri için Python 3.8+ gerekir.

**1.** Depoyu klonlayıp kök dizini Android Studio ile açın. Gradle eşitlemesi tamamlandığında API 24 veya üzeri bir emülatör seçin.

**2.** Proje kökünde sunucuyu başlatın ve terminali açık bırakın.

```powershell
# Windows · PowerShell
.\calistir.bat --sunucu testler\baslangic.json 8080
```

```bash
# Linux / macOS
./calistir.sh --sunucu testler/baslangic.json 8080
```

**3.** Android Studio’da **app → Run** ile uygulamayı açın. Emülatörde `http://10.0.2.2:8080` adresini kullanın. **Cihazları getir** düğmesine basın, T1’i seçin ve **Cihazı aç** ile devam edin. Fiziksel telefonda aynı yerel ağdaki bilgisayarın IP adresini kullanın.

> [!IMPORTANT]
> Sunucu yerel demo içindir. Geçmişi bellekte tutar ve yeniden başlatıldığında sıfırlar. HTTP trafiği şifrelenmez ve kimlik doğrulama yoktur. Yalnızca güvenilir bir yerel ağda örnek verilerle çalıştırın.

<a id="demo"></a>
## Demo

1. **Deneme paneli** bölümünde ağı **YOK** yapıp değişikliği uygulayın.
2. **Ödünç ver** ekranında kullanıcıyı seçin. Kamerayla bir [QR etiketi](demo/qr-kodlari.png) okutun veya `EKP-E1-18` yazın.
3. **İşlemi kaydet** ile yerel kaydı oluşturun. Üst çubuktaki bekleyen işlem sayısı artar.
4. Ağı **WIFI** yapın. Bekleme süresi dolduğunda uygulama eşitlemeyi dener. Başarılı yanıtla bekleyen kayıt kuyruktan çıkar.

<details>
<summary><strong>QR kodları ve beklenen sonuçlar</strong></summary>

![Üç geçerli ve bir hatalı QR örneği](demo/qr-kodlari.png)

| Kod | Beklenen sonuç |
| --- | --- |
| `EKP-E1-18` | E1 · STM32 kartı |
| `EKP-E2-19` | E2 · Raspberry Pi |
| `EKP-E3-20` | E3 · VR gözlüğü |
| `EKP-E2-91` | Hatalı kontrol hanesi · `QR_GECERSIZ` |

</details>

<a id="mimari"></a>
## Mimari

```mermaid
flowchart LR
    A[Android uygulaması] <--> B[(SQLite)]
    A <-->|HTTP / JSON| C[JVM sunucusu]
    D[JSONL simülasyonu] --> E[Ortak Kotlin kuralları]
    A --> E
    C --> E
```

| Modül | Sorumluluk |
| --- | --- |
| [core](core/src/main/kotlin/lab/Core.kt) | QR kontrolü, işlem sırası, stok ve ödünç kuralları, çakışmalar, yeniden deneme |
| [app](app/src/main/java/lab/mobile) | Kamera, işlem formu, SQLite, ağ ve pil takibi |
| [desktop](desktop/src/main/kotlin/lab/Main.kt) | HTTP sunucusu ve her komuta bir JSON satırı üreten simülatör |

**Yanıt kaybolursa** cihaz aynı işlem kimliğiyle yeniden gönderir. Wi-Fi’dan mobil ağa geçişte daha küçük bir paket onaylanabilir. Sunucu kaydında ve yerel kuyrukta görünen aynı işlem, stok hesabına yalnızca bir kez katılır.

**Yazım yarıda kalırsa** SQLite işlemi sayesinde sayaç, saat ve kuyruk birlikte önceki durumuna döner. Yeniden açılışta bekleyen kayıtlar korunur.

**Ayarlar** [başlangıç dosyasından](testler/baslangic.json) okunur. Örnekte pil eşiği %20, mobil paket sınırı iki işlem, yeniden deneme aralıkları 5, 10, 20 ve en fazla 40 saniyedir. Sunucuyu değiştirilmiş dosyayla başlattıktan sonra **Deneme paneli → Ayarları sunucudan yenile** seçeneğini kullanın.

<a id="testler"></a>
## Testler

Android cihaz olmadan da simülatörü çalıştırabilirsiniz. Aşağıdaki örnekte başlangıç stoğu 2 olan malzemeye üç adet eklenir. Yanıt kaybı ve ağ değişikliğinden sonra iki tarafta da stok **5** kalmalıdır. Altı adet tüketme isteği `STOK_YETERSIZ` ile reddedilir.

```powershell
.\calistir.bat testler\ag_gecisi\baslangic.json testler\ag_gecisi\komutlar.jsonl
python testler/dogrula.py
```

```bash
./calistir.sh testler/ag_gecisi/baslangic.json testler/ag_gecisi/komutlar.jsonl
python3 testler/dogrula.py
```

| Windows üzerinde doğrulanan senaryolar | Sonuç |
| --- | ---: |
| Sınır değerleri, ayarlar, bekleme ve kapanma | 68/68 |
| Çift ödünç ve stok yarışları | 168/168 |
| Yanıt kaybı ve yeniden deneme | 195/195 |
| Wi-Fi → mobil veri geçişi | 15/15 |
| **Toplam** | **446/446** |

<details>
<summary><strong>Windows için ek bütünleşme testleri</strong></summary>

```powershell
.\derle.bat
python testler/http_dogrula.py
python testler/mobil_dogrula.py
```

Betikler Android Studio’nun Kotlin araçlarını kullanır. Mobil test ayrıca ZXing 3.5.0 kitaplığını Android Studio veya Gradle önbelleğinde arar. HTTP üzerinden iki cihazın çakışması, kayıp yanıt, ayar yenileme, SQLite geri alma ve dört yönde 16 QR görüntüsü sınanır. Kamera izni ve gerçek cihaz yaşam döngüsü ayrıca Android üzerinde kontrol edilmelidir.

</details>

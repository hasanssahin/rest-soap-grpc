# Servisler Arası İletişimde REST, SOAP ve gRPC: Karşılaştırmalı Performans Analizi

> **Bu yazı hakkında.** Bu çalışma, lisans bitirme tezimin ("Servisler arası iletişimde SOAP, REST
> ve gRPC: Güvenlik ve Performans Analizi") devamı niteliğinde, yapay zeka desteğiyle hazırlanmış
> bir araştırmadır. Rakamlar gerçek ölçümlerdir: aşağıda anlatılan düzenek çalıştırılarak elde
> edildi.

Aynı iş mantığı, Spring Boot üzerinde üç farklı protokolle sunan üç servis olarak yazıldı; hepsi aynı
makinede, aynı JVM ayarlarıyla, aynı yük üreteciyle ölçüldü. Bu yazı önce üç yaklaşımın ne olduğunu
ve nereden geldiğini, sonra deney düzeneğini, en sonda da ölçüm sonuçlarını ve bunlardan çıkan
pratik sonuçları anlatıyor.

## İçindekiler

1. [Giriş](#1-giriş)
2. [SOAP nedir?](#2-soap-nedir)
3. [REST nedir?](#3-rest-nedir)
4. [gRPC nedir?](#4-grpc-nedir)
5. [Kavramsal karşılaştırma](#5-kavramsal-karşılaştırma)
6. [Kullanılan teknolojiler](#6-kullanılan-teknolojiler)
7. [Uygulama: üç servis, tek iş mantığı](#7-uygulama-üç-servis-tek-iş-mantığı)
8. [Deney yöntemi](#8-deney-yöntemi)
9. [Sonuçlar](#9-sonuçlar)
10. [Tartışma](#10-tartışma)
11. [Sınırlılıklar](#11-sınırlılıklar)
12. [Sonuç ve öneriler](#12-sonuç-ve-öneriler)
13. [Deneyi tekrarlamak](#13-deneyi-tekrarlamak)
14. [Kaynaklar](#14-kaynaklar)

---

## 1. Giriş

Tek parça (monolitik) bir uygulamada bir modül diğerini çağırdığında olan şey bir fonksiyon
çağrısıdır: nanosaniyeler sürer, başarısız olma ihtimali yok denecek kadar azdır ve veri bellekte
olduğu gibi aktarılır. Aynı uygulama servislere bölündüğünde bu çağrı bir ağ çağrısına dönüşür.
Artık her çağrıda veri bir biçime **serileştirilir**, bir **taşıma protokolü** üzerinden gönderilir,
karşı tarafta çözülür, yanıt için aynı yol tersinden kat edilir. Bir kullanıcı isteği arka planda
onlarca servis çağrısına yayılabildiği için, bu adımların maliyeti doğrudan sistemin gecikmesine,
donanım faturasına ve ölçeklenebilirliğine yansır.

Bu çağrıyı nasıl yapacağımız konusunda bugün üç yaygın seçenek var:

- **SOAP**: 2000'lerin kurumsal entegrasyon standardı. XML tabanlı, sözleşmesi WSDL ile tanımlı, çok
  geniş bir standartlar ailesine (WS-*) sahip.
- **REST**: Web'in kendi mimarisinden türetilmiş bir stil. Pratikte HTTP üzerinde JSON taşıyan,
  kaynak odaklı API'ler anlamına geliyor ve bugün açık ara en yaygın yaklaşım.
- **gRPC**: Google'ın 2015'te açık kaynak yaptığı, HTTP/2 ve Protocol Buffers üzerine kurulu, ikili
  (binary) bir uzak yordam çağrısı çatısı. Özellikle servisler arası (iç) iletişimde öne çıkıyor.

Bu üçü hakkında "gRPC hızlıdır", "SOAP hantaldır", "REST yeterince iyidir" gibi genel kabuller
dolaşır. Bu çalışmanın amacı bu kabulleri ölçmek: **ne kadar** hızlı, **hangi yükte**, **hangi mesaj
boyutunda** ve **bedeli ne**?

Yanıtlanmaya çalışılan sorular şunlar:

1. Aynı işi yapan üç servis arasında gecikme ve verim farkı ne kadardır?
2. Bu fark mesaj boyutu büyüdükçe nasıl değişir?
3. Eşzamanlı istemci sayısı arttıkça protokoller nasıl ölçeklenir?
4. Aynı yük altında sunucu ne kadar CPU harcar?
5. Aynı veri üç biçimde telde ne kadar yer kaplar?

Bir not: SOAP bir **protokol**, REST bir **mimari stil**, gRPC ise bir **çatı**dır (framework); yani
üçü aslında aynı türden şeyler değildir. Karşılaştırmayı anlamlı kılan, üçünün de pratikte aynı
soruya yanıt olması: "A servisi B servisinden bir şeyi nasıl ister?" Yazı boyunca üçüne birden
kısaca "protokol" denecek.

---

## 2. SOAP nedir?

### 2.1 Kısa tarihçe

SOAP, 1998'de Microsoft'ta Dave Winer, Don Box, Bob Atkinson ve Mohsen Al-Ghosein tarafından
tasarlandı. Amaç, o dönemin dağıtık nesne teknolojilerinin (DCOM, CORBA) güvenlik duvarlarından
geçememe ve platformlar arası çalışamama sorununu çözmekti: çağrıyı XML olarak yaz, herkesin açık
bıraktığı HTTP üzerinden gönder. SOAP 1.1 Mayıs 2000'de W3C'ye not olarak sunuldu; SOAP 1.2 ise
Haziran 2003'te W3C tavsiyesi (Recommendation) oldu ve 2007'de ikinci baskısı yayımlandı.

Adı başlangıçta *Simple Object Access Protocol*'ün kısaltmasıydı. 1.2 sürümüyle birlikte bu açılım
resmen bırakıldı; çünkü protokol ne özellikle basitti ne de nesne erişimiyle sınırlıydı. Bugün SOAP
yalnızca bir addır.

### 2.2 Mesaj yapısı

Bir SOAP mesajı bir XML belgesidir ve şu parçalardan oluşur:

- **Envelope (zarf)**: Kök öğe. Belgenin bir SOAP mesajı olduğunu ve hangi sürümü kullandığını belirtir.
- **Header (başlık)**, isteğe bağlı: İş verisinin dışındaki bilgileri taşır: güvenlik belirteçleri,
  işlem (transaction) bağlamı, yönlendirme bilgisi gibi. WS-* standartlarının tamamı buraya yerleşir.
- **Body (gövde)**: Asıl istek ya da yanıt verisi.
- **Fault (hata)**: Hata durumunda gövdenin içinde yer alan, standart yapılı hata öğesi.

Bu çalışmadaki servise "42 numaralı ürünü getir" demek için telden geçen isteğin tamamı şudur:

```xml
<SOAP-ENV:Envelope xmlns:SOAP-ENV="http://schemas.xmlsoap.org/soap/envelope/">
  <SOAP-ENV:Header/>
  <SOAP-ENV:Body>
    <ns2:getProductRequest xmlns:ns2="http://servicebench.dev/catalog">
      <ns2:id>42</ns2:id>
    </ns2:getProductRequest>
  </SOAP-ENV:Body>
</SOAP-ENV:Envelope>
```

Tek bir sayı (42) göndermek için 257 bayt harcanıyor. SOAP'ın performans tartışmalarının merkezinde
bu orantı vardır ve ileride ölçeceğimiz şeylerden biri de budur.

### 2.3 WSDL ve sözleşme

SOAP'ın en güçlü yanı sözleşmesidir. **WSDL** (Web Services Description Language) bir servisin hangi
işlemleri sunduğunu, her işlemin hangi mesajı alıp hangisini döndürdüğünü, bu mesajların veri
tiplerini (XML Schema, yani **XSD** ile) ve servisin hangi adreste, hangi protokolle erişilebilir
olduğunu makinenin okuyabileceği biçimde tanımlar. Bir istemci WSDL'i alır, bir araçla kod üretir ve
servisi tip güvenli biçimde çağırır.

Servis geliştirmede iki yol vardır:

- **Contract-first (önce sözleşme)**: Önce XSD/WSDL yazılır, kod ondan üretilir. Sözleşme, kodun
  yeniden düzenlenmesinden etkilenmez. Spring Web Services yalnızca bu yolu destekler; bu çalışmada da
  bu yol izlendi.
- **Code-first (önce kod)**: Önce sınıflar yazılır, WSDL onlardan üretilir. Başlaması kolaydır ama
  koddaki bir değişiklik fark edilmeden sözleşmeyi bozabilir.

### 2.4 WS-* standartları

SOAP'ı diğerlerinden asıl ayıran, çevresindeki standartlar ailesidir. Hepsi başlık (Header)
mekanizmasını kullanır ve taşıma katmanından bağımsızdır:

| Standart | Ne sağlar |
|---|---|
| WS-Security | Mesaj düzeyinde imzalama ve şifreleme, kimlik belirteçleri (ör. SAML, X.509) |
| WS-Addressing | Taşıma katmanından bağımsız adresleme ve yanıt yönlendirme |
| WS-ReliableMessaging | Mesajın tam olarak bir kez ve sırasıyla teslim edilmesi |
| WS-AtomicTransaction | Servisler arası dağıtık işlem (iki aşamalı commit) |
| WS-Policy | Servisin gereksinimlerinin (ör. "imza zorunlu") makinece okunabilir tanımı |
| MTOM | İkili verinin Base64'e çevrilmeden, ek olarak verimli taşınması |

Buradaki kritik ayrım **mesaj düzeyi güvenlik**tir. TLS bağlantıyı korur; mesaj bir aracıdan (ör. bir
entegrasyon katmanı) geçtiğinde koruma orada sona erer. WS-Security ise mesajın kendisini imzalar ve
şifreler; mesaj kaç aracıdan geçerse geçsin, kuyruğa yazılıp günler sonra okunsa bile imza geçerli
kalır. Bankacılık, sigorta, kamu ve telekom entegrasyonlarında SOAP'ın hâlâ yaşamasının temel
nedenlerinden biri budur.

### 2.5 Taşıma

SOAP kuramsal olarak taşımadan bağımsızdır; HTTP, JMS, SMTP hatta düz TCP üzerinden gönderilebilir.
Pratikte neredeyse her zaman HTTP kullanılır ve tüm çağrılar tek bir adrese **POST** ile yapılır.
Hangi işlemin çağrıldığı adresten ya da HTTP metodundan değil, gövdedeki kök öğeden (ya da SOAP
1.1'deki `SOAPAction` başlığından) anlaşılır. Bunun bir sonucu, HTTP'nin önbellekleme gibi
özelliklerinden yararlanılamamasıdır: HTTP açısından her çağrı aynı adrese yapılmış bir POST'tur.

### 2.6 Güçlü ve zayıf yanları

**Güçlü yanları**

- Katı, makinece okunabilir ve doğrulanabilir sözleşme (WSDL + XSD).
- Mesaj düzeyi güvenlik, güvenilir teslimat ve dağıtık işlem için olgun standartlar.
- Standart hata modeli (Fault).
- Taşımadan bağımsızlık; mesaj kuyruklarıyla doğal uyum.
- Yirmi yılı aşkın araç ve kurumsal ürün desteği.

**Zayıf yanları**

- XML ve zarf yapısı nedeniyle büyük mesajlar; ayrıştırma (parsing) maliyeti yüksek.
- Öğrenme eğrisi dik; WS-* ailesi karmaşık ve uygulamalar arası uyumsuzluklar yaşanabiliyor.
- Tarayıcı ve mobil istemciler için elverişsiz.
- HTTP'yi yalnızca bir tünel olarak kullandığı için web altyapısının (önbellek, durum kodları)
  sunduklarından yararlanamaz.
- Akış (streaming) desteği yok.

---

## 3. REST nedir?

### 3.1 Kısa tarihçe

REST (*Representational State Transfer*), Roy Fielding'in 2000 yılında Kaliforniya Üniversitesi
Irvine'da tamamladığı doktora tezinde tanımladığı bir **mimari stildir**. Fielding, HTTP/1.1
belirtiminin baş yazarlarındandı ve tezinde yeni bir şey icat etmekten çok, Web'in neden bu kadar iyi
ölçeklendiğini açıklayan ilkeleri adlandırdı. Yani REST bir protokol ya da standart değildir; bir
tasarım kısıtları kümesidir. Bir REST belirtimi, bir REST sürüm numarası yoktur.

### 3.2 Altı kısıt

Fielding'e göre bir mimarinin REST sayılması için şu kısıtlara uyması gerekir:

1. **İstemci-sunucu**: Arayüz kaygıları ile veri saklama kaygıları ayrılır; iki taraf birbirinden
   bağımsız gelişebilir.
2. **Durumsuzluk (stateless)**: Her istek, sunucunun onu anlaması için gereken her şeyi içerir.
   Sunucu istekler arasında istemciye ait oturum durumu tutmaz. Yatay ölçeklenmeyi kolaylaştıran
   kısıt budur: herhangi bir istek herhangi bir sunucu kopyasına gidebilir.
3. **Önbelleklenebilirlik**: Yanıtlar önbelleğe alınıp alınamayacaklarını belirtir. Bu sayede bazı
   istekler sunucuya hiç ulaşmadan yanıtlanabilir.
4. **Tek biçimli arayüz (uniform interface)**: REST'i diğer stillerden ayıran asıl kısıt. Dört alt
   ilkesi vardır: kaynakların tanımlanması (URI), kaynakların temsiller üzerinden değiştirilmesi,
   kendini açıklayan mesajlar ve uygulama durumunun bağlantılarla yönlendirilmesi (HATEOAS).
5. **Katmanlı sistem**: İstemci, karşısındakinin asıl sunucu mu yoksa bir aracı mı (yük dengeleyici,
   vekil sunucu, önbellek) olduğunu bilmek zorunda değildir.
6. **İstek üzerine kod** (isteğe bağlı): Sunucu, istemciye çalıştırılabilir kod gönderebilir
   (tarayıcıdaki JavaScript gibi).

### 3.3 Kaynaklar, temsiller ve HTTP metotları

REST'te temel soyutlama **kaynaktır** (resource): bir ürün, bir sipariş, bir ürün listesi. Her
kaynağın bir adresi (URI) vardır ve istemci kaynağın kendisiyle değil, onun bir **temsiliyle**
(representation) çalışır; bu genellikle JSON'dur. Kaynak üzerinde ne yapılacağını HTTP metodu söyler:

| Metot | Anlamı | Güvenli | Idempotent |
|---|---|:---:|:---:|
| GET | Kaynağın temsilini getir | Evet | Evet |
| POST | Yeni kaynak oluştur ya da bir işlemi tetikle | Hayır | Hayır |
| PUT | Kaynağı verilen temsille tümüyle değiştir | Hayır | Evet |
| PATCH | Kaynağı kısmen güncelle | Hayır | Hayır |
| DELETE | Kaynağı sil | Hayır | Evet |

*Güvenli*, isteğin sunucudaki durumu değiştirmediği; *idempotent*, aynı isteği birden çok kez
göndermenin tek kez göndermekle aynı sonucu verdiği anlamına gelir. Bu iki özellik süs değildir:
bir aracının bir GET yanıtını önbelleğe alabilmesi ya da bir istemcinin zaman aşımına uğrayan bir
PUT'u güvenle yeniden deneyebilmesi bu anlam sözleşmesine dayanır.

Sonuç da HTTP durum kodlarıyla bildirilir: `200 OK`, `201 Created`, `400 Bad Request`,
`404 Not Found`, `500 Internal Server Error` gibi. Aynı "42 numaralı ürünü getir" isteği REST'te
şuna dönüşür:

```http
GET /api/products/42 HTTP/1.1
Host: localhost:8081
Accept: application/json
```

İstek gövdesi yoktur; gereken her şey metot ve adreste yazılıdır.

### 3.4 Pratikteki REST ve olgunluk modeli

Bugün "REST API" denen şeylerin çoğu Fielding'in tanımını tam karşılamaz; özellikle HATEOAS nadiren
uygulanır. Leonard Richardson'ın olgunluk modeli bu yelpazeyi dört düzeyde özetler:

- **Düzey 0**: HTTP yalnızca tünel olarak kullanılır; tek adres, tek metot (SOAP'ın HTTP kullanımı
  buna denk gelir).
- **Düzey 1**: Her kaynağın kendi adresi vardır.
- **Düzey 2**: HTTP metotları ve durum kodları anlamlarına uygun kullanılır. Sektördeki API'lerin
  büyük çoğunluğu bu düzeydedir; bu çalışmadaki REST servisi de öyle.
- **Düzey 3**: Yanıtlar, istemcinin sonraki adımda yapabileceklerine dair bağlantılar içerir (HATEOAS).

### 3.5 JSON ve sözleşme

REST belirli bir veri biçimi dayatmaz ama fiilî standart **JSON**'dur. JSON insan tarafından
okunabilir, her dilde desteklenir ve XML'e göre daha az yer kaplar. Bedeli şudur: metin tabanlıdır,
alan adları her nesnede tekrar yazılır ve şema taşımaz; `"price": 12.5` ifadesinde `price`'ın bir
ondalık sayı olması gerektiğini söyleyen şey JSON'un kendisi değildir.

REST'te sözleşme zorunlu değildir. Bu boşluğu sonradan **OpenAPI** (eski adıyla Swagger) doldurdu:
uç noktaları, parametreleri ve şemaları tanımlayan, kod ve belge üretilebilen bir belirtim. Ancak
OpenAPI kullanmak bir tercihtir; SOAP'taki WSDL ya da gRPC'deki `.proto` gibi yapının ayrılmaz parçası
değildir.

### 3.6 Güçlü ve zayıf yanları

**Güçlü yanları**

- Basit ve yaygın; her dil, her araç, her tarayıcı HTTP ve JSON konuşur.
- `curl` ile denenebilir, gözle okunabilir; hata ayıklaması kolay.
- HTTP altyapısının tamamından yararlanır: önbellek, vekil sunucular, CDN, yük dengeleyiciler.
- Durumsuzluk sayesinde yatay ölçeklenmesi kolay.
- Gevşek bağlılık; istemciler tanımadıkları alanları yok sayarak çalışmaya devam edebilir.

**Zayıf yanları**

- Zorunlu bir sözleşme yok; tip güvenliği ek araçlarla (OpenAPI) sağlanır.
- Metin tabanlı JSON, ikili biçimlere göre daha büyük ve işlemesi daha maliyetli.
- İstemcinin ihtiyacından fazla (over-fetching) ya da az (under-fetching) veri dönme sorunu.
- Her işlem kaynak modeline temiz oturmaz ("siparişi iptal et" bir kaynak mı, bir eylem mi?).
- Çift yönlü akış gibi kalıplar HTTP/1.1 üzerinde doğal olarak desteklenmez.

---

## 4. gRPC nedir?

### 4.1 Kısa tarihçe

Google, servisleri arasındaki iletişim için 2000'lerin başından beri **Stubby** adlı kendi iç RPC
altyapısını kullanıyordu. HTTP/2'nin 2015'te standartlaşmasının ardından Google, Stubby'nin açık
standartlar üzerine yeniden kurulmuş hâlini aynı yıl **gRPC** adıyla açık kaynak olarak yayımladı.
Proje 2017'de Cloud Native Computing Foundation'a (CNCF) devredildi. Bugün Kubernetes, etcd, Envoy
gibi bulut altyapısı yazılımlarının iç iletişimi gRPC ile yapılır.

gRPC'nin fikri eskidir: **RPC** (Remote Procedure Call), uzak bir servisteki işlevi yerel bir
fonksiyon çağırır gibi çağırmak. Bu açıdan gRPC, REST'in kaynak odaklı dünyasından çok SOAP'ın işlem
odaklı dünyasına yakındır; SOAP'ın "sözleşmeden kod üret, işlemi çağır" modelini alır, XML ve HTTP/1.1
yerine Protocol Buffers ve HTTP/2 koyar.

### 4.2 Protocol Buffers

**Protocol Buffers** (protobuf), Google'ın 2008'de açık kaynak yaptığı, dilden bağımsız, ikili bir
serileştirme biçimi ve aynı zamanda bir arayüz tanımlama dilidir (IDL). gRPC'de sözleşme bir `.proto`
dosyasıdır:

```protobuf
service CatalogService {
  rpc GetProduct (GetProductRequest) returns (GetProductResponse);
}

message GetProductRequest {
  int64 id = 1;
}
```

Burada önemli olan `= 1` ifadesidir: bu, alanın **numarasıdır** ve telde alan adının yerine geçer.
Protobuf bir mesajı kodlarken alan adını hiç yazmaz; yalnızca alan numarası ile tel tipini tek bir
etikette birleştirir ve ardından değeri yazar. Tam sayılar **varint** ile kodlanır: küçük sayılar az
bayt tutar. Sonuç olarak `id = 42` içeren istek mesajı telde yalnızca **2 bayttır**: `0x08 0x2A`
(alan 1, varint tipi; değer 42). Aynı bilgi SOAP'ta 257 bayttı.

Bu tasarımın üç sonucu vardır:

- **Küçük mesaj**: Alan adları ve noktalama taşınmaz; sayılar ikili kodlanır.
- **Hızlı işleme**: Metin ayrıştırma, sayı-metin dönüşümü, kaçış karakterleri yoktur.
- **Şema zorunluluğu**: Bayt dizisi tek başına anlamsızdır; okumak için `.proto` gerekir. Bu aynı
  zamanda ileri ve geri uyumluluğun kuralını da verir: alan numaraları değişmediği sürece yeni alan
  eklemek eski istemcileri bozmaz.

### 4.3 HTTP/2

gRPC taşıma katmanı olarak HTTP/2 kullanır ve onun şu özelliklerinden yararlanır:

- **Çoğullama (multiplexing)**: Tek bir TCP bağlantısı üzerinde, birbirini beklemeyen çok sayıda
  eşzamanlı akış (stream) taşınır. HTTP/1.1'de bir bağlantı aynı anda tek bir istek taşıyabildiği için
  eşzamanlılık bağlantı havuzuyla sağlanır.
- **İkili çerçeveleme**: Protokolün kendisi metin değil, ikili çerçevelerden (frame) oluşur.
- **Başlık sıkıştırma (HPACK)**: Tekrarlanan başlıklar her istekte yeniden gönderilmez.
- **Akış denetimi**: Her akış ve bağlantı için alıcı, gönderenin hızını sınırlayabilir.

Her gRPC çağrısı bir HTTP/2 akışıdır. Mesajlar 5 baytlık bir önekle (1 bayt sıkıştırma bayrağı,
4 bayt uzunluk) çerçevelenir; çağrının sonucu ise yanıtın sonunda gelen **trailer** başlıklarında
(`grpc-status`, `grpc-message`) bildirilir. HTTP durum kodu, çağrı başarısız olsa bile genellikle
200'dür; hata bilgisi gRPC'nin kendi durum kodlarıyla taşınır.

### 4.4 Dört çağrı türü

HTTP/2 akışları çift yönlü olduğu için gRPC, istek-yanıt kalıbının ötesine geçer:

| Tür | İstemci gönderir | Sunucu gönderir | Örnek kullanım |
|---|---|---|---|
| Unary | 1 mesaj | 1 mesaj | Klasik istek-yanıt |
| Server streaming | 1 mesaj | N mesaj | Büyük sonuç kümeleri, canlı bildirimler |
| Client streaming | N mesaj | 1 mesaj | Dosya yükleme, toplu veri gönderme |
| Bidirectional streaming | N mesaj | N mesaj | Sohbet, canlı telemetri |

Bu çalışmada adil bir karşılaştırma için yalnızca **unary** çağrılar ölçüldü; çünkü diğer üç türün
REST ve SOAP'ta doğrudan karşılığı yoktur.

### 4.5 Çatının sundukları

gRPC yalnızca bir tel biçimi değildir; dağıtık sistemlerde tekrar tekrar ihtiyaç duyulan şeyleri
protokolün parçası yapar:

- **Kod üretimi**: `.proto`'dan on'dan fazla dilde istemci ve sunucu iskeleti üretilir.
- **Son tarih (deadline)**: İstemci "bu yanıtı en geç 200 ms içinde istiyorum" der; bu bilgi çağrı
  zinciri boyunca aktarılır ve süresi dolan iş her halkada iptal edilir.
- **İptal**: İstemci vazgeçtiğinde sunucu bundan haberdar olur.
- **Durum kodları**: `OK`, `NOT_FOUND`, `INVALID_ARGUMENT`, `DEADLINE_EXCEEDED`, `UNAVAILABLE` gibi
  17 standart kod.
- **Metadata ve interceptor'lar**: Kimlik doğrulama, izleme (tracing), günlükleme gibi yatay
  kaygılar için.
- **İstemci tarafı yük dengeleme, yeniden deneme, sağlık denetimi** gibi yerleşik mekanizmalar.

### 4.6 Güçlü ve zayıf yanları

**Güçlü yanları**

- Küçük mesajlar ve düşük serileştirme maliyeti.
- HTTP/2 çoğullaması sayesinde tek bağlantıda yüksek eşzamanlılık.
- Zorunlu ve katı sözleşme; çok dilli kod üretimi.
- Akış (streaming) desteği.
- Son tarih, iptal ve durum kodlarının protokolün parçası olması.

**Zayıf yanları**

- Mesajlar insan tarafından okunamaz; hata ayıklamak için özel araç (ör. `grpcurl`) gerekir.
- Tarayıcılar HTTP/2 çerçevelerine doğrudan erişemediği için tarayıcıdan çağırmak gRPC-Web ve bir vekil
  sunucu gerektirir.
- HTTP önbellekleme altyapısından yararlanamaz (tüm çağrılar POST'tur).
- Uzun ömürlü tek bağlantı, bağlantı düzeyinde (L4) yük dengeleyicilerle iyi geçinmez; istek düzeyinde
  (L7) dengeleme ya da istemci tarafı dengeleme gerekir.
- Derleme sürecine kod üretim adımı ekler; ekibin `.proto` yönetimini öğrenmesi gerekir.

---

## 5. Kavramsal karşılaştırma

| | SOAP | REST | gRPC |
|---|---|---|---|
| Ne olduğu | Protokol (W3C standardı) | Mimari stil | RPC çatısı |
| İlk ortaya çıkışı | 1998 (1.1: 2000, 1.2: 2003) | 2000 | 2015 |
| Temel soyutlama | İşlem (operation) | Kaynak (resource) | Yordam (procedure) |
| Veri biçimi | XML | Genellikle JSON | Protocol Buffers (ikili) |
| Taşıma | Çoğunlukla HTTP/1.1; JMS, SMTP de olabilir | HTTP (1.1, 2 ya da 3) | HTTP/2 |
| Sözleşme | WSDL + XSD, zorunlu | İsteğe bağlı (OpenAPI) | `.proto`, zorunlu |
| Kod üretimi | Var, olgun | İsteğe bağlı | Var, çatının merkezinde |
| Akış (streaming) | Yok | Sınırlı (SSE, parçalı aktarım) | Dört tür, çift yönlü dahil |
| İnsan tarafından okunabilirlik | Okunur ama kalabalık | Çok iyi | Yok (ikili) |
| Tarayıcı desteği | Zayıf | Doğal | gRPC-Web ve vekil sunucu ile |
| HTTP önbelleği | Kullanılamaz | Kullanılır | Kullanılamaz |
| Hata modeli | SOAP Fault | HTTP durum kodları | gRPC durum kodları |
| Güvenlik | TLS + mesaj düzeyi (WS-Security) | TLS + OAuth 2.0/JWT | TLS/mTLS + belirteç tabanlı |
| Son tarih ve iptal | Protokolde yok | Protokolde yok | Protokolün parçası |
| Tipik kullanım alanı | Kurumsal ve kurumlar arası entegrasyon | Dışa açık API'ler, web ve mobil | Servisler arası iç iletişim |

Aynı ürün bilgisinin üç biçimdeki hâli aradaki farkı somutlaştırıyor. Bu çalışmadaki 42 numaralı
ürün JSON olarak **332 bayt**, SOAP zarfı içinde XML olarak **780 bayt**, protobuf olarak **215
bayt** (5 baytlık gRPC çerçeve öneki dahil) tutuyor. Hata durumunu da karşılaştıralım; var olmayan
bir ürün istendiğinde:

- **REST** `404 Not Found` durum kodu ve gövdede bir `application/problem+json` belgesi döndürür.
- **SOAP** `500` durum kodu ve gövdede `faultcode` değeri `Client` olan bir `Fault` öğesi döndürür.
- **gRPC** HTTP düzeyinde `200` döndürür; hata, trailer'daki `grpc-status: 5` (`NOT_FOUND`) ile
  bildirilir.

Üç servisin kaynak kodunda bu üç hata yolu da uygulanmıştır.

---

## 6. Kullanılan teknolojiler

Üç servis de aynı dil, aynı çatı ve aynı JVM üzerinde çalışıyor; değişen tek şey iletişim katmanı.
Her protokol için Spring Boot'un o protokole önerdiği, varsayılan ayarlarıyla gelen yığın kullanıldı.

| Katman | Teknoloji | Sürüm |
|---|---|---|
| Dil ve çalışma zamanı | Java (OpenJDK) | 25 |
| Uygulama çatısı | Spring Boot | 4.2.0 |
| | Spring Framework | 7.1.0 |
| Derleme | Apache Maven (wrapper ile) | 3.9.16 |
| **REST** sunucusu | Spring MVC + gömülü Apache Tomcat | Tomcat 11.0.27 |
| REST serileştirme | Jackson | 3.1.8 |
| **SOAP** sunucusu | Spring Web Services + gömülü Apache Tomcat | Spring WS 5.1.0 |
| SOAP serileştirme | JAXB (Jakarta XML Binding) + SAAJ | JAXB 4.0 |
| SOAP sözleşmesinden kod üretimi | `jaxb2-maven-plugin` (xjc) | 4.3.1 |
| **gRPC** sunucusu | Spring Boot gRPC starter + grpc-java, Netty üzerinde | grpc-java 1.84.1 |
| gRPC serileştirme | Protocol Buffers | 4.36.2 (proto3) |
| gRPC sözleşmesinden kod üretimi | `protobuf-maven-plugin` + `protoc-gen-grpc-java` | 5.1.12 |
| Yük üreteci: REST istemcisi | Spring `RestClient` + Apache HttpClient 5 | 5.6.5 |
| Yük üreteci: SOAP istemcisi | Spring WS `WebServiceTemplate` + Apache HttpClient 5 | 5.6.5 |
| Yük üreteci: gRPC istemcisi | grpc-java engelleyici (blocking) stub | 1.84.1 |
| Gecikme ölçümü | HdrHistogram | 2.2.2 |
| Analiz ve grafikler | Python + matplotlib | |

Birkaç seçimin gerekçesi:

- **Spring Boot 4.2 ve gRPC**: Spring Boot, 4.x serisiyle birlikte gRPC'yi birinci sınıf bir starter
  olarak destekliyor (`spring-boot-starter-grpc-server`). Böylece üç servis de aynı yapılandırma
  modeliyle, üçüncü taraf bir kütüphaneye gerek kalmadan yazılabildi.
- **Tomcat ve Netty**: REST ve SOAP servisleri Tomcat üzerinde, istek başına bir iş parçacığı
  modeliyle çalışıyor (varsayılan havuz: 200 iş parçacığı). gRPC servisi ise Netty'nin olay döngüsü
  (event loop) modeliyle çalışıyor. Bu fark bir adaletsizlik değil, karşılaştırılan şeyin parçası:
  Spring Boot'ta bu protokolleri seçtiğinizde elde ettiğiniz çalışma zamanı budur.
- **JAXB + SAAJ**: Spring WS'in varsayılan ve güncel sürümlerinde tek SOAP mesaj modeli SAAJ'dır.
  SAAJ, mesajın tamamını bellekte bir DOM ağacı olarak kurar; bu, büyük mesajlarda belirleyici bir
  maliyet kalemidir ve sonuçlarda açıkça görülecek.
- **Veritabanı yok**: Veri, sabit bir tohumdan (seed) üretilen ve bellekte duran 10.000 üründen
  oluşuyor. Bir veritabanı, ölçülmek istenen iletişim maliyetinin üzerine onunla ilgisi olmayan
  bir gürültü ekleyecekti.

---

## 7. Uygulama: üç servis, tek iş mantığı

### 7.1 Proje yapısı

Proje yedi modüllü bir Maven projesidir:

```
core/            Protokolden bağımsız alan modeli ve iş mantığı (ProductCatalog, OrderProcessor)
soap-contract/   catalog.xsd ve ondan üretilen JAXB sınıfları
grpc-contract/   catalog.proto ve ondan üretilen protobuf/gRPC sınıfları
rest-service/    REST servisi       (port 8081)
soap-service/    SOAP servisi       (port 8082, WSDL: /ws/catalog.wsdl)
grpc-service/    gRPC servisi       (port 9090)
benchmark/       Yük üreteci
scripts/         run-benchmark.sh (servisleri başlatır, testi koşar), analyze.py (tablo ve grafikler)
results/         Ham ölçüm verileri, özet tablolar ve grafikler
```

Karşılaştırmanın anlamlı olması için en önemli tasarım kararı şu: **iş mantığı tek bir yerde,
`core` modülünde duruyor ve üç servis de aynı sınıfları çağırıyor.** Servislerin kendi kodları
yalnızca protokol katmanından ibaret: isteği al, alan nesnesine çevir, `core`'u çağır, sonucu
protokolün tipine çevirip döndür.

### 7.2 Alan modeli ve işlemler

Örnek alan bir ürün kataloğu. Her üç servis de aynı üç işlemi sunuyor:

| İşlem | REST | SOAP | gRPC |
|---|---|---|---|
| Ürün getir | `GET /api/products/{id}` | `getProductRequest` | `GetProduct` |
| Ürünleri listele | `GET /api/products?offset=&limit=` | `listProductsRequest` | `ListProducts` |
| Sipariş oluştur | `POST /api/orders` | `createOrderRequest` | `CreateOrder` |

Bir ürün 12 alandan oluşuyor: tam sayılar, ondalık sayılar, bir mantıksal değer, kısa ve uzun metinler
ve bir metin listesi. Bu çeşitlilik bilinçli; çünkü serileştirme biçimleri farklı veri tiplerinde
farklı davranır.

```java
public record Product(long id, String sku, String name, String description, String category,
                      double price, String currency, int stock, double rating, boolean available,
                      List<String> tags, long createdAt) {}
```

Sipariş oluşturma işlemi siparişi doğrular, her kalemin ürününü katalogdan bulur, toplam tutarı
hesaplar ve bir onay döndürür. Sipariş kalıcı olarak saklanmaz.

### 7.3 REST servisi

REST servisi sıradan bir Spring MVC denetleyicisidir. Alan nesneleri (Java `record`'ları) doğrudan
Jackson ile JSON'a çevrilir; arada ayrı bir aktarım nesnesi katmanı yoktur.

```java
@RestController
@RequestMapping("/api")
public class CatalogController {

    @GetMapping("/products/{id}")
    public Product getProduct(@PathVariable long id) {
        return catalog.get(id);
    }

    @PostMapping("/orders")
    @ResponseStatus(HttpStatus.CREATED)
    public OrderConfirmation createOrder(@RequestBody OrderRequest request) {
        return orders.place(request);
    }
}
```

### 7.4 SOAP servisi

SOAP servisi contract-first yazıldı: önce `catalog.xsd` tanımlandı, JAXB sınıfları derleme sırasında
bu şemadan üretildi, WSDL ise çalışma zamanında aynı şemadan türetilip `/ws/catalog.wsdl` adresinde
yayımlanıyor. Uç nokta, gelen mesajın kök öğesine göre eşleşiyor:

```java
@Endpoint
public class CatalogEndpoint {

    @PayloadRoot(namespace = NAMESPACE, localPart = "getProductRequest")
    @ResponsePayload
    public GetProductResponse getProduct(@RequestPayload GetProductRequest request) {
        GetProductResponse response = new GetProductResponse();
        response.setProduct(toXml(catalog.get(request.getId())));
        return response;
    }
}
```

Burada alan nesnesinden JAXB sınıfına bir eşleme (`toXml`) gerekiyor; çünkü üretilen sınıflar
sözleşmeye aittir, iş mantığına değil. Aynı durum gRPC için de geçerli.

> **Geliştirme sırasında karşılaşılan bir tuzak:** Yapılandırma sınıfına alışkanlıkla `@EnableWs` eklendiğinde servis
> açıldı ama her isteğe 404 döndü. Nedeni, Spring Boot'un web servisleri otomatik yapılandırmasının
> `@EnableWs` gördüğünde tümüyle geri çekilmesi ve `MessageDispatcherServlet`'i kaydetmemesiydi.
> Spring Boot ile `@EnableWs` yazmaya gerek yok; yazmak zarar veriyor.

### 7.5 gRPC servisi

gRPC servisi, `.proto` dosyasından üretilen taban sınıfı genişletiyor. Spring Boot, uygulama
bağlamındaki her gRPC servis bean'ini kendiliğinden sunucuya kaydediyor:

```java
@Service
public class CatalogGrpcService extends CatalogServiceGrpc.CatalogServiceImplBase {

    @Override
    public void getProduct(GetProductRequest request, StreamObserver<GetProductResponse> observer) {
        Product product;
        try {
            product = catalog.get(request.getId());
        } catch (ProductNotFoundException e) {
            observer.onError(Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
            return;
        }
        observer.onNext(GetProductResponse.newBuilder().setProduct(toProto(product)).build());
        observer.onCompleted();
    }
}
```

### 7.6 Geliştirici deneyimi üzerine bir not

Üç servisi art arda yazmak, performanstan bağımsız bir karşılaştırma da sunuyor. REST servisi en az
kodla yazılan oldu: sözleşme dosyası yok, kod üretimi yok, eşleme katmanı yok. SOAP ve gRPC'de ise
bir sözleşme dosyası, derlemeye eklenen bir kod üretim adımı ve alan nesneleri ile üretilen sınıflar
arasında elle yazılmış eşleme kodu var. Karşılığında bu ikisinde sözleşme tektir, makinece
doğrulanabilir ve istemci kodu da aynı dosyadan üretilir; REST'te istemci elle yazıldı.

---

## 8. Deney yöntemi

### 8.1 Ortam

| | |
|---|---|
| Makine | Apple M5 Pro işlemcili Mac (model kimliği Mac17,8) |
| Çekirdek | 18 (işletim sisteminin bildirdiği dağılım: 6 "Super" + 12 "Performance") |
| Bellek | 24 GB |
| İşletim sistemi | macOS 26.7 |
| JVM | OpenJDK 25.0.5 (Homebrew), G1 çöp toplayıcı (varsayılan) |
| Servis JVM ayarları | `-Xms2g -Xmx2g`, üçü için de aynı |
| Yük üreteci JVM ayarları | `-Xms4g -Xmx4g` |
| Ağ | Geri döngü (loopback) arayüzü; istemci ve sunucular aynı makinede |

Servislerin hiçbirinde protokole özel bir ayar yapılmadı: Tomcat'in iş parçacığı havuzu, gRPC'nin
yürütücüsü (executor), HTTP/2 pencere boyutları varsayılan değerlerinde. TLS ve sıkıştırma (gzip)
üçünde de kapalı.

### 8.2 Senaryolar

Protokoller arasındaki farkın mesaj boyutuna göre nasıl değiştiğini görebilmek için dört senaryo
tanımlandı:

| Senaryo | İşlem | İstek | Yanıt | Neyi temsil ediyor |
|---|---|---|---|---|
| `get-product` | Rastgele bir ürünü getir | Çok küçük | Küçük (tek ürün) | Tipik nokta sorgusu; protokolün sabit maliyeti |
| `list-100` | Rastgele bir konumdan 100 ürün | Çok küçük | Orta (100 ürün) | Sayfalanmış liste |
| `list-1000` | Rastgele bir konumdan 1000 ürün | Çok küçük | Büyük (1000 ürün) | Toplu veri aktarımı; serileştirme maliyeti |
| `create-order` | 10 kalemli sipariş oluştur | Orta | Küçük | Yazma işlemi; istek tarafında serileştirme |

### 8.3 Yük üreteci

Hazır bir araç (k6, JMeter, ghz) yerine yük üreteci bu çalışma için Java ile yazıldı. Nedeni şu: bu çalışma
"servisler arası iletişim"i ölçüyor ve bir servis diğerini bir HTTP aracıyla değil, kendi dilindeki
istemci kütüphanesiyle çağırır. Bu yüzden her protokol, bir Java servisinin gerçekte kullanacağı
istemciyle çağrılıyor:

- REST için Spring `RestClient` ve Jackson,
- SOAP için Spring WS `WebServiceTemplate` ve JAXB,
- gRPC için üretilmiş engelleyici stub, tek bir kanal (yani tek bir HTTP/2 bağlantısı) üzerinden.

Ölçülen süre, bir çağrının **uçtan uca** süresidir: alan nesnesinin tel tipine çevrilmesi,
serileştirme, gönderim, sunucudaki işlem, yanıtın alınması, çözülmesi ve yeniden alan nesnesine
çevrilmesi. Her üç istemci de sonuçta aynı Java nesnesini üretir. REST ve SOAP istemcileri aynı
HTTP istemcisini (Apache HttpClient 5, HTTP/1.1, kalıcı bağlantı havuzu) kullanır; böylece ikisi
arasındaki fark yalnızca mesaj biçiminden ve çatıdan kaynaklanır.

Teste başlamadan önce yük üreteci bir **eşdeğerlik denetimi** yapar: aynı ürünü, aynı sayfayı ve aynı
siparişi üç servisten de ister ve dönen nesnelerin birebir aynı olduğunu doğrular. Farklı veri
döndüren servisleri karşılaştırmanın anlamı olmazdı.

### 8.4 İki yük modeli

Tek bir yük modeli yanıltıcı olabildiği için iki ayrı model kullanıldı:

**Kapalı döngü (closed loop): "Servis ne kadarını kaldırır?"**
N eşzamanlı istemci vardır; her biri bir önceki yanıt gelir gelmez bir sonraki isteği gönderir.
N = 1, 16, 64 ve 256 için ölçüm yapıldı. Bu model azami verimi (istek/saniye) verir. N = 1 durumu
ayrıca özeldir: hiçbir kuyruklanma olmadığı için bir çağrının "çıplak" süresini gösterir.

**Açık döngü (open loop): "Belirli bir yükte çağıran ne kadar bekler?"**
İstekler, yanıtların ne kadar hızlı geldiğinden bağımsız olarak sabit bir hızda başlatılır ve
gecikme, isteğin **başlatılması gereken** andan itibaren ölçülür. Kapalı döngüde sunucu yavaşladığında
istemciler de yavaşlar ve ölçüm, en kötü anları olduğundan iyi gösterir; bu hataya *coordinated
omission* denir. Açık döngü bunu önler. Her senaryo için hız, kapalı döngüde en yavaş protokolün
ulaştığı azami verimin yarısı olarak seçildi; böylece üç protokol de **aynı** ve hepsinin
kaldırabildiği bir yük altında karşılaştırılır. Sunucu CPU kullanımını protokoller arasında
karşılaştırmak için doğru yer de burasıdır: iş aynı, harcanan CPU farklı.

### 8.5 Ölçülen büyüklükler

- **Verim**: Ölçüm penceresinde tamamlanan istek sayısı / süre.
- **Gecikme**: Ortalama, p50, p90, p95, p99, p99,9 ve en yüksek değer. Yüzdelikler HdrHistogram ile,
  her isteğin süresi nanosaniye çözünürlüğünde kaydedilerek hesaplanır. Ortalamaya değil yüzdeliklere
  bakmak önemlidir: p99 = 5 ms, isteklerin %1'inin 5 ms'den uzun sürdüğü anlamına gelir ve bir kullanıcı
  isteği onlarca servis çağrısına yayıldığında o %1 sıradan bir durum hâline gelir.
- **Sunucu CPU kullanımı**: Sunucu sürecinin ölçüm penceresinde harcadığı CPU süresi / pencere süresi;
  birimi "çekirdek"tir (2,0 = iki çekirdeği tümüyle kullanmış). Bundan istek başına CPU süresi türetilir.
- **İstemci CPU kullanımı**: Aynı ölçüm, yük üreteci süreci için. Servisler arası iletişimde çağıran
  taraf da bir servistir; onun harcadığı CPU da maliyetin parçasıdır.
- **Bellek**: Sunucu sürecinin fiziksel bellek kullanımı (RSS).
- **Mesaj boyutu**: Her senaryoda istek ve yanıt gövdelerinin bayt cinsinden boyutu. HTTP başlıkları
  dahil değildir.
- **Hata sayısı**: Başarısız çağrılar.

### 8.6 Ölçüm süreci

1. Üç servis aynı JVM ayarlarıyla başlatılır.
2. Eşdeğerlik denetimi yapılır ve mesaj boyutları ölçülür.
3. **JIT ısınması**: Her protokol ve senaryo 20 saniye boyunca yük altında çalıştırılır; bu veriler
   atılır. JVM, sık çalışan kodu çalışma sırasında derleyip iyileştirdiği için ısınmamış bir JVM'i
   ölçmek yanıltıcı olur.
4. **Kapalı döngü**: Her (senaryo, eşzamanlılık) hücresinde üç protokol art arda ölçülür; her ölçüm
   5 saniyelik ısınma ve 10 saniyelik ölçüm penceresinden oluşur.
5. **Açık döngü**: Her senaryoda üç protokol art arda, aynı sabit hızda ölçülür (yine 5 + 10 saniye).
6. 4. ve 5. adımlar **üç tur** tekrarlanır. Raporlanan değerler üç turun **medyanıdır**; özet
   tablolarda turlar arası en düşük ve en yüksek değerler de verilir.

Protokollerin her hücrede art arda ölçülmesi ve tüm taramanın üç kez yinelenmesi, makinedeki yavaş
değişimlerin (ısınma, arka plan işleri) tek bir protokolü kayırmasını önlemek içindir. Aynı anda
yalnızca bir servis yük altındadır; diğer ikisi boşta bekler.

### 8.7 Yöntemle ilgili bir ders: yük üretecini de ölçmek gerekir

İlk deneme koşularında REST ve SOAP beklenmedik biçimde yavaş çıktı: `get-product` senaryosunda REST
64 eşzamanlı istemciyle saniyede yaklaşık 34 bin istekte kalıyordu. Sunucunun CPU kullanımına
bakıldığında yalnızca 1,4 çekirdek kullandığı, yük üretecinin ise 6,5 çekirdek harcadığı görüldü.
Yani darboğaz sunucuda değil, istemcideydi: o sırada HTTP katmanı olarak JDK'nın yerleşik
`java.net.http.HttpClient`'ı kullanılıyordu ve yüksek eşzamanlılıkta sınırlayan o oluyordu.

HTTP katmanı Apache HttpClient 5 ile değiştirildiğinde aynı senaryoda REST'in verimi yaklaşık
**129 bin istek/saniyeye** çıktı; sunucu CPU kullanımı da 5 çekirdeğe yükseldi. Bu iki rakam kısa,
tek turluk deneme koşularından geliyor ve aşağıdaki sonuçların parçası değil; ama gösterdikleri şey
önemli: **yük üreteci yanlış seçilseydi, "REST gRPC'nin yarısı kadar hızlı" gibi tümüyle yanlış bir
sonuca varılacaktı.** Aşağıdaki ölçümlerin tamamı Apache HttpClient 5 ile alındı ve her ölçümde
istemcinin CPU kullanımı da kaydedildi.

---

## 9. Sonuçlar

Asıl ölçüm 180 ayrı ölçümden oluştu ve toplam **58,4 milyon istek** gönderildi. **Hiçbir istek hata
vermedi.** Ölçüm boyunca işletim sistemi herhangi bir ısıl kısıtlama (thermal throttling) kaydetmedi;
yine de turlar arasında küçük bir kayma var (bkz. bölüm 11). Aşağıdaki tüm değerler üç turun medyanıdır. Ham veriler `results/main/results.csv` dosyasında, turlar
arası en düşük ve en yüksek değerleri de içeren tabloların tamamı `results/main/summary.md`
dosyasındadır.

### 9.1 Mesaj boyutları

| Senaryo | | REST (JSON) | SOAP (XML) | gRPC (protobuf) |
|---|---|---:|---:|---:|
| `get-product` | istek | (gövde yok) | 257 | 7 |
| | yanıt | 332 | 780 | 215 |
| `list-100` | yanıt | 36.848 | 58.480 | 24.557 |
| `list-1000` | yanıt | 370.610 | 585.710 | 247.861 |
| `create-order` | istek | 523 | 1.400 | 182 |
| | yanıt | 121 | 460 | 46 |

Değerler bayt cinsinden gövde boyutlarıdır; gRPC değerleri 5 baytlık çerçeve önekini içerir.

![Yanıt gövdesi boyutu](../results/main/charts/payload-response.png)

- Protobuf her senaryoda en küçük biçim. Liste yanıtlarında **JSON protobuf'tan 1,5 kat, SOAP 2,4 kat
  büyük.**
- Fark küçük mesajlarda oransal olarak açılıyor, çünkü SOAP zarfının sabit bir maliyeti var:
  `create-order` yanıtında aynı altı alan protobuf'ta 46, JSON'da 121, SOAP'ta 460 bayt (10 kat).
- JSON ile protobuf arasındaki farkın 1,5 katta kalmasının nedeni verinin yapısı: ürünlerin büyük
  kısmı metin (ad, açıklama, etiketler) ve metin her iki biçimde de aynı baytlarla taşınıyor.
  Sayısal ağırlıklı bir veride fark daha büyük olurdu.

Ağ bant genişliğinin kısıtlı ya da ücretli olduğu durumlarda bu tablo doğrudan maliyettir: 1000
ürünlük bir yanıtı saniyede 1000 kez döndüren bir servis REST ile yaklaşık 371 MB/sn, SOAP ile 586
MB/sn, gRPC ile 248 MB/sn veri üretir.

### 9.2 Tek istemciyle gecikme: bir çağrının çıplak maliyeti

Tek bir istemci istekleri art arda gönderdiğinde kuyruklanma olmaz; ölçülen süre bir çağrının
kendisidir.

| Senaryo | REST p50 | SOAP p50 | gRPC p50 | SOAP / REST |
|---|---:|---:|---:|---:|
| `get-product` | 0,048 ms | 0,171 ms | 0,061 ms | 3,6× |
| `list-100` | 0,145 ms | 1,994 ms | 0,134 ms | 13,8× |
| `list-1000` | 0,782 ms | 19,776 ms | 0,719 ms | 25,3× |
| `create-order` | 0,059 ms | 0,208 ms | 0,064 ms | 3,5× |

- **REST ile gRPC başa baş.** Küçük mesajlarda REST biraz daha hızlı (48 µs'ye karşı 61 µs), büyük
  mesajlarda gRPC biraz daha hızlı (0,72 ms'ye karşı 0,78 ms). Aradaki fark mikrosaniyeler düzeyinde.
- **SOAP açık ara en yavaş ve mesaj büyüdükçe arayı açıyor**: tek üründe 3,6 kat, 100 üründe 14 kat,
  1000 üründe 25 kat. 1000 ürünlük bir yanıt REST ve gRPC'de 1 ms'nin altında, SOAP'ta 20 ms.
- SOAP'ın gecikmesi mesaj boyutuyla neredeyse doğrusal artıyor (100 ürün 2 ms, 1000 ürün 20 ms); bu,
  sürenin neredeyse tamamının XML'in üretilmesi ve ayrıştırılmasına gittiğini gösteriyor.

### 9.3 Azami verim

![Azami verim](../results/main/charts/throughput.png)

| Senaryo | Eşzamanlılık | REST | SOAP | gRPC |
|---|---:|---:|---:|---:|
| `get-product` | 1 | 20.561 | 5.835 | 16.306 |
| | 16 | 89.479 | 40.649 | 69.138 |
| | 64 | 122.475 | 47.250 | 76.836 |
| | 256 | **132.019** | 48.767 | 83.106 |
| `list-100` | 1 | 6.842 | 499 | 7.447 |
| | 16 | 49.426 | 4.669 | 42.636 |
| | 64 | **54.767** | 4.650 | 47.945 |
| | 256 | 53.412 | 4.136 | 45.807 |
| `list-1000` | 1 | 1.239 | 50 | 1.390 |
| | 16 | 7.787 | 395 | 9.974 |
| | 64 | 7.960 | 414 | **10.873** |
| | 256 | 7.698 | 180 | 9.717 |
| `create-order` | 1 | 16.887 | 4.757 | 15.738 |
| | 16 | 81.234 | 35.727 | 68.513 |
| | 64 | 96.465 | 39.386 | 77.144 |
| | 256 | **106.861** | 41.202 | 82.033 |

Birim: istek/saniye. Kalın değerler o senaryodaki en yüksek verimdir.

- **Küçük mesajlarda en yüksek verim REST'te**: `get-product`'ta saniyede 132 bin istek; gRPC 83 bin
  (REST'in %63'ü), SOAP 49 bin (%37'si). Bu, "gRPC her zaman en hızlısıdır" beklentisine ters düşen
  bir sonuç. Dikkat çekici olan, gRPC sunucusunun bu sırada yalnızca 2,9 çekirdek kullanması (REST
  5,8 çekirdek kullanıyor): gRPC işlemciyi tüketmeden sınırına ulaşıyor. Bunun tek bağlantıyla
  ilgisi bölüm 9.7'de ayrıca inceleniyor.
- **Mesaj büyüdükçe sıralama değişiyor.** `list-100`'de REST'in üstünlüğü %14'e iniyor;
  `list-1000`'de gRPC öne geçiyor ve REST'ten **%37 daha fazla** istek karşılıyor. Büyük mesajlarda
  belirleyici olan serileştirme maliyeti ve protobuf burada avantajını gösteriyor.
- **SOAP her senaryoda en düşük verime sahip** ve fark mesaj boyutuyla büyüyor: küçük mesajlarda
  REST'in %37-39'u, 100 üründe %8,5'i, 1000 üründe %5'i.
- **SOAP en ağır senaryoda çöküyor.** `list-1000`'de eşzamanlılık 64'ten 256'ya çıktığında SOAP'ın
  verimi 414'ten 180'e düşüyor, medyan gecikmesi 1,1 saniyeye, p99'u 5,3 saniyeye çıkıyor ve turlar
  arası oynaklık çok artıyor (82 ile 191 arası). Sunucunun CPU kullanımı bu sırada 12 çekirdeğe
  fırlıyor. Hata yok, ama servis fiilen kullanılamaz durumda. En olası açıklama bellek baskısı:
  SAAJ her mesajı bellekte bir DOM ağacı olarak kuruyor ve 586 KB'lık 256 yanıtın aynı anda kurulması
  2 GB'lık yığını (heap) zorlayıp çöp toplayıcıyı sürekli çalıştırıyor. Bu, çöp toplama
  günlükleriyle ayrıca doğrulanmadı; bu yüzden bir açıklama önerisi olarak okunmalı. REST ve gRPC
  aynı koşulda verimlerini koruyor.

### 9.4 Eşit yük altında gecikme

Verim tablosu servisin sınırını gösterir; ama bir servis normalde sınırında çalışmaz. Aşağıdaki
ölçümde üç protokole de aynı sabit hızda istek gönderildi (açık döngü).

![Sabit yük altında gecikme](../results/main/charts/open-loop-latency.png)

| Senaryo ve yük | Protokol | p50 | p95 | p99 | p99,9 |
|---|---|---:|---:|---:|---:|
| `get-product` @ 25.000/sn | REST | 0,057 | 0,066 | 0,135 | 7,864 |
| | SOAP | 0,303 | 0,402 | 1,222 | 8,438 |
| | gRPC | 0,072 | 0,086 | **0,097** | **1,228** |
| `list-100` @ 2.400/sn | REST | 0,186 | 0,197 | 0,282 | 0,607 |
| | SOAP | 2,308 | 2,439 | 3,447 | 4,198 |
| | gRPC | 0,184 | 0,196 | **0,203** | **0,432** |
| `list-1000` @ 200/sn | REST | 2,039 | 2,595 | 3,015 | 9,028 |
| | SOAP | 23,101 | 26,313 | 29,704 | 32,539 |
| | gRPC | 2,105 | 2,830 | 2,955 | 9,257 |
| `create-order` @ 21.000/sn | REST | 0,062 | 0,071 | 0,128 | 3,074 |
| | SOAP | 0,334 | 0,438 | 1,191 | 6,414 |
| | gRPC | 0,069 | 0,078 | **0,085** | **0,853** |

Birim: milisaniye.

- **Medyanda REST ile gRPC yine başa baş**; SOAP küçük mesajlarda 5 kat, büyük mesajlarda 11-12 kat
  daha yavaş.
- **Kuyruk gecikmesinde (p99 ve ötesi) gRPC daha öngörülebilir.** Küçük mesajlı iki senaryoda
  gRPC'nin p99,9 değeri REST'inkinin 4-6 kat altında (`get-product`: 1,2 ms'ye karşı 7,9 ms;
  `create-order`: 0,85 ms'ye karşı 3,1 ms). Aynı eğilim kapalı döngüde de görülüyor: 16 eşzamanlı
  istemcide `get-product` p99'u gRPC'de 0,34 ms, REST'te 0,98 ms; `list-1000`'de 64 istemciyle
  gRPC 8,8 ms, REST 40,8 ms. Yani iki protokolün ortalaması aynı olsa da, REST'in en yavaş
  istekleri gRPC'nin en yavaş isteklerinden belirgin biçimde daha yavaş.

Bir not: `list-1000` satırında REST ve gRPC'nin medyanı (yaklaşık 2 ms), tek istemcili kapalı döngü
ölçümündeki değerden (0,7-0,8 ms) yüksek. Saniyede 200 istek çok düşük bir yük; istekler arasında
işlemci çekirdekleri ve iş parçacıkları boşa düşüyor ve her istek "soğuk" başlıyor. Bu, protokolden
bağımsız bir donanım ve işletim sistemi etkisi ve üç protokolü de aynı biçimde etkiliyor.

### 9.5 CPU maliyeti

Aynı işi yapmak için ne kadar işlemci harcandığı, bulut ortamında doğrudan faturaya yansıyan
büyüklüktür.

**Eşit yük altında sunucu CPU'su (açık döngü):**

![İstek başına sunucu CPU süresi](../results/main/charts/server-cpu-per-request.png)

| Senaryo ve yük | REST | SOAP | gRPC | SOAP / REST |
|---|---:|---:|---:|---:|
| `get-product` @ 25.000/sn | 27,9 µs | 131,5 µs | 38,2 µs | 4,7× |
| `list-100` @ 2.400/sn | 91,7 µs | 885,8 µs | 87,5 µs | 9,7× |
| `list-1000` @ 200/sn | 1.480 µs | 8.765 µs | 1.210 µs | 5,9× |
| `create-order` @ 21.000/sn | 32,8 µs | 160,8 µs | 34,1 µs | 4,9× |

Birim: istek başına sunucu CPU süresi, mikrosaniye.

Somut karşılığı: saniyede 25.000 `get-product` isteğini karşılamak için REST servisi 0,7 çekirdek,
gRPC servisi 0,96 çekirdek, SOAP servisi **3,3 çekirdek** kullandı. Orta düzey yükte REST ile gRPC
sunucu tarafında aynı sınıfta; SOAP aynı iş için 5 ila 10 kat fazla işlemci istiyor.

**Yoğun yük altında sunucu ve istemci CPU'su (kapalı döngü, 16 eşzamanlı istemci):**

| Senaryo | Sunucu REST | Sunucu SOAP | Sunucu gRPC | İstemci REST | İstemci SOAP | İstemci gRPC |
|---|---:|---:|---:|---:|---:|---:|
| `get-product` | 37,9 | 152,3 | 34,6 | 55,0 | 201,0 | 31,3 |
| `list-100` | 132,3 | 1.276 | 88,9 | 157,3 | 2.071 | 78,6 |
| `list-1000` | 1.051 | 14.705 | 557 | 1.120 | 23.179 | 447 |
| `create-order` | 45,5 | 197,5 | 34,7 | 63,9 | 210,7 | 31,8 |

Birim: istek başına CPU süresi, mikrosaniye.

- **Yük arttıkça gRPC'nin CPU verimliliği öne çıkıyor.** Yoğun yükte gRPC sunucusu, küçük mesajlarda
  REST'ten %9-24, büyük mesajlarda %33-47 daha az CPU harcıyor.
- **İstemci tarafında fark daha da büyük**: gRPC istemcisi her senaryoda REST istemcisinin yaklaşık
  **yarısı** kadar CPU kullanıyor. Servisler arası iletişimde çağıran taraf da bir servis olduğu için
  bu, göz ardı edilmemesi gereken bir kalem: bir çağrının toplam maliyeti (sunucu + istemci)
  `get-product`'ta REST için 93 µs, gRPC için 66 µs, SOAP için 353 µs.
- **SOAP'ta istemci, sunucudan da pahalı.** 1000 ürünlük yanıtı çözmek istemcide istek başına 23 ms
  CPU tutuyor; aynı iş gRPC'de 0,45 ms (yaklaşık 50 kat fark).

### 9.6 Bellek, açılış süresi ve paket boyutu

| | REST | SOAP | gRPC |
|---|---:|---:|---:|
| Çalıştırılabilir jar boyutu | 20,2 MB | 23,3 MB | 24,5 MB |
| Açılış süresi | 0,56 sn | 0,63 sn | 0,45 sn |
| Boşta bellek (RSS) | 326 MB | 327 MB | 340 MB |
| Yük sonrası bellek (RSS) | 1.360 MB | 2.445 MB | 1.526 MB |

Paket boyutu, açılış süresi ve boştaki bellek kullanımı açısından üç servis arasında pratikte
fark yok. Yük sonrasındaki bellek rakamı ise dikkatli okunmalı: üç servis de 2 GB'lık sabit bir
yığınla çalıştı ve RSS, JVM'in o ana kadar dokunduğu belleği gösterir, o an ihtiyaç duyduğunu değil.
Yine de tablo bir şey söylüyor: REST ve gRPC yığının bir kısmını hiç kullanmadı, **SOAP ise tamamını
kullandı**. Bu, 9.3'teki bellek baskısı açıklamasıyla tutarlı.

### 9.7 Ek deney: gRPC'de kanal sayısı

9.3'te gRPC'nin küçük mesajlarda REST'in gerisinde kaldığını ve bunu işlemciyi tüketmeden yaptığını
gördük. Akla gelen ilk açıklama şu: yük üretecindeki gRPC istemcisi tek bir kanal, yani tek bir HTTP/2
bağlantısı kullanıyor; REST istemcisi ise eşzamanlı istemci sayısı kadar bağlantı açıyor. gRPC'nin
kendi performans kılavuzu da yüksek yükte çağrıları birden çok kanala dağıtmayı öneriyor. Bunu sınamak
için ayrı bir deney yapıldı: aynı gRPC servisine çağrılar 1, 2, 4 ve 8 kanala sırayla dağıtıldı
(3 tur, 33,4 milyon istek, hata yok). Ham veriler `results/grpc-channels/` dizininde.

**256 eşzamanlı istemciyle:**

| Senaryo | Kanal | Verim (istek/sn) | p99 (ms) | Sunucu CPU (µs/istek) | İstemci CPU (µs/istek) |
|---|---:|---:|---:|---:|---:|
| `get-product` | 1 | 82.542 | 4,5 | 35,4 | 27,7 |
| | 2 | **89.243** | 6,5 | 55,9 | 34,4 |
| | 4 | 60.899 | 16,1 | 124,1 | 114,5 |
| | 8 | 62.519 | 21,5 | 155,9 | 124,5 |
| `list-100` | 1 | 41.015 | 10,3 | 102,0 | 85,5 |
| | 2 | 46.348 | 16,1 | 132,8 | 108,9 |
| | 4 | **52.626** | 19,6 | 174,9 | 126,4 |
| | 8 | 51.771 | 36,3 | 197,0 | 136,7 |

Sonuç beklenenden farklı çıktı:

- **Kanal eklemek verimi sınırlı ölçüde artırıyor**: `get-product`'ta 2 kanalla %8, `list-100`'de
  4 kanalla %28. Hiçbir kanal sayısı gRPC'yi `get-product`'ta REST'in 132 binlik verimine
  yaklaştırmıyor.
- **Bedeli yüksek.** Kanal sayısı arttıkça istek başına CPU maliyeti hızla yükseliyor: 8 kanalda
  sunucu, tek kanala göre istek başına 2 ila 4,4 kat fazla CPU harcıyor. Kuyruk gecikmesi de kötüleşiyor
  (p99: 4,5 ms'den 21,5 ms'ye).
- **Küçük mesajlarda 4 ve 8 kanal, tek kanaldan daha kötü**: verim 82 binden 61-63 bine düşüyor.

Yani tek bağlantı, bu düzenekte gRPC için bir darboğaz olmaktan çok bir **verimlilik kaynağı**. Olası
açıklama şu: tek bağlantıda bütün çağrılar aynı olay döngüsünden geçtiği için ağ yazma ve okuma
işlemleri kendiliğinden gruplanıyor (bir sistem çağrısıyla birçok mesaj gidiyor) ve iş parçacıkları
sürekli meşgul olduğu için uyandırma maliyeti oluşmuyor. Çağrılar birçok bağlantıya dağıldığında bu
gruplanma kayboluyor. Ayrıca bu makinede istemci ve sunucu aynı çekirdekleri paylaştığı için, artan
CPU kullanımı ikisinin birbirinin önünü kesmesine yol açıyor. Bu açıklama profil alınarak
doğrulanmadı; ayrı makinelerde, gerçek bir ağ üzerinde sonuç farklı çıkabilir.

Buradan çıkan ders, genel bir kuralın ("yüksek yükte kanal sayısını artır") körü körüne
uygulanmaması gerektiği: bu düzenekte en iyi sonuç senaryoya göre 1, 2 ya da 4 kanalla alındı ve
yanlış seçim verimi %25 düşürdü.

---

## 10. Tartışma

### 10.1 SOAP neden bu kadar pahalı?

SOAP'ın maliyeti üç katmandan geliyor ve üçü de mesaj boyutuyla büyüyor:

1. **XML'in kendisi.** Her alan bir açılış ve bir kapanış etiketiyle, ad alanı önekiyle birlikte
   yazılıyor. Aynı veri JSON'dan 1,6 kat, protobuf'tan 2,4 kat fazla bayt tutuyor; bu baytların
   hepsinin üretilmesi, kopyalanması ve ayrıştırılması gerekiyor.
2. **Çift temsil.** Spring WS'te bir mesaj önce SAAJ ile bir DOM ağacına, sonra JAXB ile Java
   nesnelerine dönüşüyor (yanıtta tersi). Yani her mesaj bellekte iki kez kuruluyor. REST'te Jackson
   baytlardan doğrudan nesneye, gRPC'de protobuf yine doğrudan nesneye gidiyor.
3. **Bellek baskısı.** DOM ağaçları büyük ve kısa ömürlü; çöp toplayıcının yükünü artırıyor ve yüksek
   eşzamanlılıkta 9.3'te görülen çöküşe yol açıyor.

Burada adil olmak gerek: ölçülen şey "SOAP protokolü" değil, **Spring WS + SAAJ + JAXB yığınıdır**.
Akış tabanlı (StAX) bir SOAP yığını bu maliyetin bir kısmını azaltırdı. Ancak Spring Boot ile bir SOAP
servisi yazan birinin varsayılan olarak elde ettiği performans budur.

### 10.2 REST ile gRPC neden bu kadar yakın?

Bu çalışmanın en şaşırtıcı sonucu buydu. Yaygın beklenti gRPC'nin REST'ten birkaç kat
hızlı olduğu yönünde; ölçümde ise ikisi tek çağrı süresinde başa baş çıktı. Birkaç neden var:

- **JSON serileştirme artık çok hızlı.** Jackson yıllardır iyileştiriliyor ve JVM'in JIT derleyicisi
  bu sıcak kod yollarını çok iyi iyileştiriyor. JSON ile protobuf arasındaki fark, bu veri kümesinde
  mesaj boyutunda 1,5 kat, CPU'da ise orta yükte neredeyse sıfır.
- **Verinin yapısı.** Ürünlerin çoğu metin. Protobuf'un asıl kazancı sayısal ve iç içe yapılı
  verilerdedir; metni o da UTF-8 olarak kopyalar.
- **HTTP/1.1 kalıcı bağlantılarla hızlıdır.** Yerel ağda, bağlantılar açık tutulduğunda HTTP/1.1'in
  istek başına maliyeti düşüktür. HTTP/2'nin çoğullama ve başlık sıkıştırma kazançları asıl olarak
  gerçek ağ gecikmesi olan, bağlantı kurmanın pahalı olduğu ortamlarda ortaya çıkar.
- **gRPC'nin de sabit maliyetleri var.** HTTP/2 çerçeveleme, akış denetimi ve olay döngüsü ile
  uygulama iş parçacıkları arasındaki el değiştirmeler küçük mesajlarda protobuf'un kazancını
  dengeliyor.

gRPC'nin üstünlüğü ölçümde üç yerde ortaya çıktı: **büyük mesajlarda verim** (%37 fazla), **yoğun
yükte CPU verimliliği** (özellikle istemcide yarı yarıya) ve **kuyruk gecikmesi** (p99,9'da 4-6 kat
daha iyi). Yani gRPC "her çağrıyı hızlandıran" bir şey değil; "yük altında daha verimli ve daha
öngörülebilir" bir şey.

### 10.3 Protokol mü, çalışma zamanı mı?

Bu çalışma üç protokolü karşılaştırıyor gibi görünse de, aslında üç **yığını** karşılaştırıyor:
Tomcat üzerinde Spring MVC ve Jackson; Tomcat üzerinde Spring WS, SAAJ ve JAXB; Netty üzerinde
grpc-java ve protobuf. Ölçülen farkların ne kadarının protokolden, ne kadarının çatıdan, ne kadarının
iş parçacığı modelinden geldiğini bu deney ayırmıyor. Örneğin REST'in kuyruk gecikmesinin gRPC'den
kötü olması JSON'la değil, Tomcat'in istek başına iş parçacığı modeliyle ya da HTTP/1.1 bağlantı
havuzuyla ilgili olabilir. Bölüm 8.7'deki istemci olayı da aynı şeyi söylüyor: yalnızca HTTP istemci
kütüphanesini değiştirmek REST'in sonucunu dört kat değiştirdi.

Pratik çıkarım şu: **protokol seçimi kadar, o protokolün hangi kütüphaneyle ve nasıl
yapılandırılarak kullanıldığı da önemli.** Rakamlar bu yığınlar için geçerli; başka bir dilde ya da
başka bir çatıda sıralama değişebilir.

---

## 11. Sınırlılıklar

Sonuçları yorumlarken şu kısıtlar akılda tutulmalı:

- **İstemci ve sunucular aynı makinede çalıştı.** Yük üreteci ile servisler aynı 18 çekirdeği
  paylaştı. Yüksek eşzamanlılıkta ikisinin toplam CPU kullanımı makinenin sınırına yaklaştı (ör.
  SOAP'ta sunucu 7-9, istemci 8-10 çekirdek). Bu yüzden azami verim rakamları tek başına sunucunun
  değil, **istemci-sunucu çiftinin bu makinedeki** sınırını gösterir. Eşit yük altındaki gecikme ve
  istek başına CPU ölçümleri bu kısıttan çok daha az etkilenir; karşılaştırmada onlar daha
  güvenilir.
- **Gerçek ağ yok.** Geri döngü arayüzünde gecikme, paket kaybı ve bant genişliği sınırı yoktur. Gerçek
  bir ağda mesaj boyutu farkları (ve dolayısıyla protobuf'un avantajı) daha belirgin hâle gelir;
  HTTP/2'nin tek bağlantı üzerinden çoğullaması da bağlantı kurma maliyeti yüksek olduğunda daha çok
  kazandırır.
- **TLS kapalı.** Üretimde servisler arası trafik çoğunlukla şifrelidir. TLS, üç protokole de maliyet
  ekler; bu maliyetin protokoller arasında nasıl dağıldığı ölçülmedi.
- **Sıkıştırma kapalı.** gzip, XML ve JSON'un boyut dezavantajını büyük ölçüde kapatır, karşılığında
  CPU harcar.
- **Tek donanım, tek işletim sistemi.** Ölçümler iki farklı türde çekirdek içeren bir
  Apple Silicon işlemcide, macOS üzerinde yapıldı. Üretim ortamlarının çoğu Linux ve x86/ARM
  sunuculardır; mutlak rakamlar oraya taşınamaz, oranlar ise yaklaşık olarak taşınabilir.
- **Varsayılan ayarlar.** Hiçbir yığın ayarlanmadı (tuning). Her birinin kendi içinde
  iyileştirilebilecek yanları var; bölüm 9.7 bunun gRPC için bir örneği.
- **Tek veri kümesi.** Metin ağırlıklı bir ürün kataloğu kullanıldı. Sayısal ağırlıklı, ikili (binary)
  içerikli ya da derin iç içe yapılı verilerde oranlar farklı olur.
- **Yalnızca unary çağrılar.** gRPC'nin akış (streaming) yetenekleri, SOAP'ın WS-Security gibi
  mesaj düzeyi özellikleri ölçülmedi. Bunlar, performans dışındaki seçim ölçütleridir.
- **İş mantığı yok denecek kadar hafif.** Gerçek bir serviste veritabanı sorgusu, dış çağrılar ve iş
  kuralları vardır ve bunlar genellikle milisaniyeler sürer. Protokolün maliyeti burada ölçülenden çok
  daha küçük bir pay tutar: 5 ms süren bir veritabanı sorgusunun yanında 48 µs ile 61 µs arasındaki
  fark görünmez. SOAP'ın büyük mesajlardaki 20 ms'lik maliyeti ise görünür kalır.
- **Kısa ölçüm pencereleri ve turlar arası oynaklık.** Her ölçüm 10 saniye sürdü ve üç kez
  tekrarlandı. Verimde turlar arası fark (en yüksek ile en düşük arası, medyana oranla) 48 hücrenin
  34'ünde %10'un altında, medyanı %5,6. Üçüncü tur ortalamada ilk turdan yaklaşık %6 daha yavaştı;
  makine uzun süre tam yük altında çalıştığı için bunun nedeni büyük olasılıkla ısınma. Ayrıca
  ölçümün ilk bölümünde makine pilde, kalanında şarjda çalıştı. Protokoller her hücrede art arda
  ölçüldüğü için bu kayma üçünü de benzer biçimde etkiler ve sıralamayı değiştirecek büyüklükte
  değildir; ama %5-10'un altındaki farklar anlamlı sayılmamalı. Daha uzun pencereler özellikle
  p99,9 gibi uç yüzdelikleri daha kararlı hâle getirirdi.

---

## 12. Sonuç ve öneriler

### 12.1 Başta sorulan soruların yanıtları

1. **Gecikme ve verim farkı ne kadar?** REST ile gRPC tek çağrı süresinde başa baş (aralarındaki fark
   mikrosaniyeler). SOAP küçük mesajlarda 3,5 kat, büyük mesajlarda 25 kata kadar daha yavaş.
2. **Mesaj büyüdükçe ne oluyor?** REST-gRPC dengesi gRPC lehine kayıyor (1000 üründe %37 daha fazla
   verim). SOAP'ın dezavantajı hızla büyüyor.
3. **Eşzamanlılık arttıkça ne oluyor?** REST ve gRPC verimlerini koruyor. SOAP büyük mesajlarda ve
   yüksek eşzamanlılıkta çöküyor. gRPC, tek bağlantı üzerinden küçük mesajlarda REST'in gerisinde
   kalıyor.
4. **Sunucu ne kadar CPU harcıyor?** Orta yükte REST ile gRPC aynı düzeyde; yoğun yükte gRPC %9-47
   daha verimli, istemci tarafında yaklaşık yarı yarıya. SOAP aynı iş için 5-10 kat fazla CPU istiyor.
5. **Veri telde ne kadar yer kaplıyor?** Protobuf en küçük; JSON 1,5 kat, SOAP 2,4 kat büyük.

### 12.2 Hangisini ne zaman seçmeli?

Ölçümlerden çıkan en önemli sonuç şu: **REST ile gRPC arasındaki performans farkı, çoğu sistemde
seçimi belirleyecek kadar büyük değil; SOAP ile diğer ikisi arasındaki fark ise öyle.** Dolayısıyla
REST ile gRPC arasındaki tercihi çoğu zaman performans değil, diğer özellikler belirlemeli.

**REST'i seçin, eğer:**

- API dışa açıksa: tarayıcılar, mobil uygulamalar, iş ortakları, üçüncü taraf geliştiriciler.
- Basitlik, hata ayıklama kolaylığı ve araç desteği öncelikliyse.
- HTTP önbelleklemesinden yararlanabilecekseniz.
- Mesajlarınız küçük ya da orta boyluysa ve saniyede on binlerce isteğin altındaysanız. Bu ölçümde
  REST bu koşullarda gRPC'den geri kalmadı.

**gRPC'yi seçin, eğer:**

- İletişim servisler arasındaysa ve iki ucu da siz yönetiyorsanız.
- Katı, tek kaynaktan üretilen bir sözleşme ve çok dilli istemci üretimi istiyorsanız.
- Akış (streaming), son tarih (deadline) aktarımı ve iptal gibi yeteneklere ihtiyacınız varsa.
- Büyük mesajlar taşıyorsanız ya da yük yüksekse: CPU verimliliği ve kuyruk gecikmesi burada fark
  yaratıyor.
- Bant genişliği kısıtlı ya da ücretliyse.

**SOAP'ı seçin, eğer:**

- Karşı taraf bunu gerektiriyorsa: bankalar, kamu kurumları, sigorta ve telekom sistemleri, eski
  kurumsal uygulamalar.
- Mesaj düzeyi güvenlik (WS-Security), güvenilir teslimat ya da dağıtık işlem gibi WS-* standartlarına
  gerçekten ihtiyacınız varsa.

Yeni bir sistemde, bu gereksinimler yokken SOAP'ı performans açısından savunmak mümkün değil. Var
olan bir SOAP entegrasyonunda ise en önemli pratik öneri **mesajları küçük tutmak**: SOAP'ın maliyeti
mesaj boyutuyla doğrusal artıyor; sayfa boyutunu 1000'den 100'e indirmek çağrı süresini 20 ms'den
2 ms'ye düşürüyor.

### 12.3 Genel çıkarımlar

- **Ölçmeden karar vermeyin.** "gRPC hızlıdır" doğru ama eksik bir cümle. Bu ölçümde gRPC, küçük
  mesajlarda ve tek bağlantıda REST'ten daha düşük verim verdi; büyük mesajlarda ve kuyruk
  gecikmesinde ise açıkça daha iyiydi.
- **Ortalamaya değil yüzdeliklere bakın.** REST ile gRPC'nin medyanları aynıydı, p99,9 değerleri
  arasında 6 kata varan fark vardı.
- **Yük üretecinizi de ölçün.** İstemci kütüphanesini değiştirmek sonucu dört kat değiştirdi.
- **İstemcinin maliyetini unutmayın.** Servisler arası iletişimde her sunucu aynı zamanda bir
  istemcidir.

---

## 13. Deneyi tekrarlamak

Kaynak kodun tamamı, ham ölçüm verileri ve grafikleri üreten betikler bu depodadır.

```bash
# Derle
./mvnw -DskipTests package

# Tam ölçüm (yaklaşık 50 dakika): servisleri başlatır, ölçer, kapatır
scripts/run-benchmark.sh results/main

# Tablo ve grafikleri üret
python3 -m venv .venv && .venv/bin/pip install matplotlib
.venv/bin/python scripts/analyze.py results/main
```

Gereksinimler: JDK 25, Python 3. Maven kurmaya gerek yoktur. Farklı bir makinede mutlak rakamlar
değişecektir; oranların ve sıralamanın benzer çıkması beklenir, ama bunu ancak ölçüm gösterir.
Ayrıntılar için depodaki `README.md` dosyasına bakın.

---

## 14. Kaynaklar

1. Fielding, R. T. (2000). *Architectural Styles and the Design of Network-based Software
   Architectures*. Doktora tezi, University of California, Irvine.
   <https://ics.uci.edu/~fielding/pubs/dissertation/top.htm>
2. W3C (2000). *Simple Object Access Protocol (SOAP) 1.1*. W3C Note.
   <https://www.w3.org/TR/2000/NOTE-SOAP-20000508/>
3. W3C (2007). *SOAP Version 1.2 Part 1: Messaging Framework (Second Edition)*. W3C Recommendation.
   <https://www.w3.org/TR/soap12-part1/>
4. W3C (2001). *Web Services Description Language (WSDL) 1.1*. W3C Note. <https://www.w3.org/TR/wsdl>
5. OASIS (2006). *Web Services Security: SOAP Message Security 1.1*.
   <https://docs.oasis-open.org/wss/v1.1/>
6. Fielding, R., Nottingham, M., Reschke, J. (2022). *RFC 9110: HTTP Semantics*.
   <https://www.rfc-editor.org/rfc/rfc9110>
7. Thomson, M., Benfield, C. (2022). *RFC 9113: HTTP/2*. <https://www.rfc-editor.org/rfc/rfc9113>
8. Peon, R., Ruellan, H. (2015). *RFC 7541: HPACK: Header Compression for HTTP/2*.
   <https://www.rfc-editor.org/rfc/rfc7541>
9. Bray, T. (2017). *RFC 8259: The JavaScript Object Notation (JSON) Data Interchange Format*.
   <https://www.rfc-editor.org/rfc/rfc8259>
10. Nottingham, M., Wilde, E., Dalal, S. (2023). *RFC 9457: Problem Details for HTTP APIs*.
    <https://www.rfc-editor.org/rfc/rfc9457>
11. Fowler, M. (2010). *Richardson Maturity Model*.
    <https://martinfowler.com/articles/richardsonMaturityModel.html>
12. gRPC Authors. *gRPC Documentation*. <https://grpc.io/docs/>
13. gRPC Authors. *gRPC over HTTP2*.
    <https://github.com/grpc/grpc/blob/master/doc/PROTOCOL-HTTP2.md>
14. gRPC Authors. *Performance Best Practices*. <https://grpc.io/docs/guides/performance/>
15. Google. *Protocol Buffers: Encoding*. <https://protobuf.dev/programming-guides/encoding/>
16. Tene, G. *HdrHistogram: A High Dynamic Range Histogram*. <https://hdrhistogram.org/>
17. Spring. *Spring Boot Reference Documentation*. <https://docs.spring.io/spring-boot/>
18. Spring. *Spring Web Services Reference Documentation*. <https://docs.spring.io/spring-ws/docs/current/reference/html/>

# REST, SOAP ve gRPC: Karşılaştırmalı Performans Analizi

Aynı iş mantığını üç farklı protokolle sunan üç Spring Boot servisi, bunları ölçen bir yük üreteci ve
ölçüm sonuçlarını anlatan bir araştırma yazısı.

**Araştırma yazısı: [docs/ARASTIRMA.md](docs/ARASTIRMA.md)** ([PDF](docs/ARASTIRMA.pdf))

Blog yazısı olarak da yayımlandı:
[Türkçe](https://hasansahin.dev/tr/blog/rest-soap-grpc-performans-analizi) ·
[English](https://hasansahin.dev/en/blog/rest-soap-grpc-performance-analysis)

> **In English.** Three Spring Boot services expose the same business logic over REST/JSON, SOAP and
> gRPC. A custom load generator (closed and open loop, HdrHistogram) measures latency, throughput,
> CPU, memory and message sizes on one machine with identical JVM settings. The full write-up is in
> [docs/blog-en.md](docs/blog-en.md); raw results are under [results/](results/). The rest of this
> README is in Turkish; the commands are the same in any language.

## Bu çalışma hakkında

Bu çalışma, lisans bitirme tezimin ("Servisler arası iletişimde SOAP, REST ve gRPC: Güvenlik ve
Performans Analizi") devamı niteliğinde, yapay zeka desteğiyle hazırlanmış bir araştırmadır.
Rakamlar gerçek ölçümlerdir: bu depodaki düzenek çalıştırılarak elde edildi ve ham hâlleri `results/`
altında duruyor.

PDF'i yeniden üretmek için (Chrome gerekir):
`.venv/bin/pip install markdown && .venv/bin/python scripts/make_pdf.py`

## İçerik

| Dizin | Açıklama |
|---|---|
| `core/` | Protokolden bağımsız alan modeli ve iş mantığı |
| `rest-service/` | REST/JSON servisi (Spring MVC, Tomcat), port 8081 |
| `soap-contract/` | SOAP sözleşmesi: `catalog.xsd` ve üretilen JAXB sınıfları |
| `soap-service/` | SOAP servisi (Spring Web Services, Tomcat), port 8082 |
| `grpc-contract/` | gRPC sözleşmesi: `catalog.proto` ve üretilen sınıflar |
| `grpc-service/` | gRPC servisi (grpc-java, Netty), port 9090 |
| `benchmark/` | Yük üreteci (kapalı ve açık döngü, HdrHistogram) |
| `scripts/` | `run-benchmark.sh`, `analyze.py` ve diğer grafik betikleri (`analyze_en.py`, `analyze_blog_*.py`) |
| `results/` | Ham ölçüm verileri (CSV), özet tablolar ve grafikler |
| `docs/` | Araştırma yazısı (`ARASTIRMA.md`, PDF) ve blog sürümleri (`blog-tr.md`, `blog-en.md`) |

## Gereksinimler

- JDK 25 (`JAVA_HOME` ayarlı ya da `java` PATH üzerinde)
- Grafikler için Python 3 ve matplotlib
- Maven kurmaya gerek yok; depo Maven wrapper (`./mvnw`) içerir

## Derleme

```bash
./mvnw -DskipTests package
```

## Servisleri elle çalıştırmak

```bash
java -jar rest-service/target/rest-service-1.0.0.jar
java -jar soap-service/target/soap-service-1.0.0.jar
java -jar grpc-service/target/grpc-service-1.0.0.jar
```

REST:

```bash
curl localhost:8081/api/products/42
curl "localhost:8081/api/products?offset=0&limit=5"
curl -X POST localhost:8081/api/orders -H 'Content-Type: application/json' -d '{
  "customerId": 1,
  "items": [{"productId": 42, "quantity": 2}],
  "shippingAddress": {"street": "Kaiserstrasse 12", "city": "Frankfurt", "postalCode": "60311", "country": "DE"},
  "note": "test"
}'
```

SOAP (WSDL: <http://localhost:8082/ws/catalog.wsdl>):

```bash
curl localhost:8082/ws -H 'Content-Type: text/xml' -d '
<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
                  xmlns:c="http://servicebench.dev/catalog">
  <soapenv:Body>
    <c:getProductRequest><c:id>42</c:id></c:getProductRequest>
  </soapenv:Body>
</soapenv:Envelope>'
```

gRPC (sunucuda reflection açık olduğu için `.proto` dosyası vermeye gerek yok):

```bash
grpcurl -plaintext -d '{"id": 42}' localhost:9090 servicebench.catalog.v1.CatalogService/GetProduct
```

## Performans testini çalıştırmak

```bash
# Tam ölçüm: 3 tur, yaklaşık 50 dakika. Sonuçlar results/main altına yazılır.
scripts/run-benchmark.sh results/main

# Hızlı deneme (yaklaşık 3 dakika)
scripts/run-benchmark.sh results/smoke --rounds=1 --duration=3 --warmup=1 --global-warmup=3

# Tablo ve grafikleri üret
python3 -m venv .venv && .venv/bin/pip install matplotlib
.venv/bin/python scripts/analyze.py results/main
```

Aynı verilerden başka grafik sürümleri de üretilebilir: `scripts/analyze_en.py` İngilizce etiketli
grafikleri (`charts-en/`), `scripts/analyze_blog_tr.py` ve `scripts/analyze_blog_en.py` ise dar sayfalar
için 2×2 düzenli sürümleri (`charts-blog/`, `charts-blog-en/`) yazar. Hepsi aynı biçimde çalışır:
`.venv/bin/python scripts/analyze_en.py results/main`

Betik üç servisi aynı JVM ayarlarıyla başlatır, yük üretecini çalıştırır ve servisleri kapatır.
Ölçüm sırasında makinede başka ağır bir iş çalıştırmayın.

Yük üretecinin seçenekleri (`--anahtar=değer`):

| Seçenek | Varsayılan | Açıklama |
|---|---|---|
| `--protocols` | `rest,soap,grpc` | Ölçülecek protokoller |
| `--scenarios` | `get-product,list-100,list-1000,create-order` | Ölçülecek senaryolar |
| `--concurrency` | `1,16,64,256` | Kapalı döngüde eşzamanlı istemci sayıları |
| `--rounds` | `3` | Tüm taramanın tekrar sayısı |
| `--warmup` / `--duration` | `5` / `10` | Her ölçümde ısınma ve ölçüm süresi (saniye) |
| `--global-warmup` | `20` | Başlangıçta protokol ve senaryo başına JIT ısınması (saniye) |
| `--open-loop-fraction` | `0.5` | Açık döngü hızı: en yavaş protokolün azami veriminin bu oranı (0: kapalı) |
| `--http-client` | `apache` | REST ve SOAP istemcilerinin HTTP katmanı (`apache` ya da `jdk`) |
| `--grpc-extra-channels` | yok | Ek gRPC istemcileri; ör. `2,4,8` çağrıları o kadar kanala dağıtır |

## Çıktılar

Her ölçüm dizininde:

- `results.csv`: her ölçümün ham sonucu (tur, protokol, senaryo, verim, gecikme yüzdelikleri, CPU, bellek)
- `payload-sizes.csv`: istek ve yanıt gövdelerinin boyutları
- `services.csv`: jar boyutu, açılış süresi, boşta bellek kullanımı
- `environment.txt`: donanım, işletim sistemi, JVM ve çalıştırma parametreleri
- `summary.md` ve `charts/`: `analyze.py` tarafından üretilen tablolar ve grafikler

## Lisans

[MIT](LICENSE)

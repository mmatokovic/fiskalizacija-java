# fiskalizacija-java

[![build](https://github.com/mmatokovic/fiskalizacija-java/actions/workflows/build.yml/badge.svg)](https://github.com/mmatokovic/fiskalizacija-java/actions/workflows/build.yml)
[![Maven Central](https://img.shields.io/maven-central/v/io.github.mmatokovic.fiskalizacija/fiskalizacija-core)](https://central.sonatype.com/artifact/io.github.mmatokovic.fiskalizacija/fiskalizacija-core)
[![License: Apache 2.0](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
![Java 21+](https://img.shields.io/badge/Java-21%2B-orange)

[README na hrvatskom](README-HR.md)

Java client for Croatian fiscalization to Porezna uprava, the Croatian Tax Administration: **Fiskalizacija 2.0 (B2B)**
eRačun (e-invoices) and eIzvještavanje (e-reporting), and **Fiskalizacija 1.0 (B2C)** invoices to consumers.

- All four messages: `EvidentirajERacun` (issued and received), `EvidentirajNaplatu`, `EvidentirajOdbijanje`, `EvidentirajIsporukuZaKojuNijeIzdanERacun`, plus `OvlastenjaFiskalizacije` (fetching authorisations)
- Reads UBL 2.1 eRačun (HR CIUS, Invoice and CreditNote, also inside a StandardBusinessDocument envelope)
- Fiskalizacija 1.0 (B2C): invoices with ZKI and JIR, QR code link, payment data changes, tips and business premises working hours (technical specification v2.7)
- XAdES-B request signing and response signature verification, including the chain up to the FINA CA
- Validation against the official XSD schemas before sending, OIB check digit when reading UBL
- **No external dependencies** in `fiskalizacija-core`: only JDK 21+ (`java.xml`, `java.xml.crypto`, `java.net.http`)

> **Java compatibility:** the next release and this source branch require Java 21+. The currently published
> artifacts (including `fiskalizacija-eracun` 0.2.0) retain their Java 17+ baseline.
>
> Status: unreleased source. Tested against the official Porezna uprava examples, **not yet tested against the
> Porezna uprava test environment** (see [Open questions](#open-questions)). Tests for the test environment exist,
> see [Test environment](#test-environment).

Unofficial library, not affiliated with or endorsed by Porezna uprava, FINA or APIS IT.

The API uses the Croatian names from the official specification and XSD schemas (`Racun` = invoice,
`Naplata` = payment collection, `Odbijanje` = rejection, `Potpisivac` = signer), so it maps one to one to the
Porezna uprava documentation.

## Installation

From Maven Central:

```xml
<dependency>
    <groupId>io.github.mmatokovic.fiskalizacija</groupId>
    <artifactId>fiskalizacija-core</artifactId>
    <version>0.1.0</version>
</dependency>
```

For JPMS projects: `requires io.github.mmatokovic.fiskalizacija;`

eRačun validation and invoice totals (`ERacunValidator`, `Iznosi`) are in a separate module, from version 0.2.0:

```xml
<dependency>
    <groupId>io.github.mmatokovic.fiskalizacija</groupId>
    <artifactId>fiskalizacija-eracun</artifactId>
    <version>0.2.0</version>
</dependency>
```

> **HR CIUS / KPD update (1 January 2027).** `ERacunValidator` currently uses HR CIUS 1.0.4 for both Invoice
> and CreditNote, and does not apply the January 2027 validator. Passing `HR-BR-25` alone does not establish that
> a KPD code is valid on the invoice date. For invoices issued from 1 January 2027, review your item-to-KPD
> mappings and run the [official January 2027 Schematron](https://porezna.gov.hr/fiskalizacija/bezgotovinski-racuni/eracun)
> after EN 16931 validation. The upstream [PHIVE rules 5.x line](https://github.com/phax/phive-rules#news-and-noteworthy)
> requires Java 21; the SDK uses released PHIVE 5.1.4, which does not include 1.0.5 yet.

## Example

```java
var potpisivac = Potpisivac.izP12(Path.of("application-certificate.p12"), password);
var client = B2bClient.builder(Okruzenje.TEST, potpisivac).build();

Racun racun = UblParser.racun(Files.readAllBytes(Path.of("eracun.xml")));
Rezultat r = client.evidentirajERacun(VrstaERacuna.IZLAZNI, racun);

if (r.prihvacen()) {
    archive.save(r.idZahtjeva(), r.soapZahtjev(), r.soapOdgovor(), r.primljeno());
} else if (r.prihvacenBezProvjerePotpisa()) {
    log.error("Accepted, but the response signature is {}; do not resend", r.potpisOdgovora());
} else {
    log.warn("Porezna rejected the request: {} {}", r.greska().sifra(), r.greska().opis());
}
```

Payments and rejections need no UBL, only the invoice identifiers:

```java
client.evidentirajNaplatu(new Naplata("1-P1-1", LocalDate.of(2026, 3, 1), "12345678903", "11111111119",
        LocalDate.of(2026, 3, 15), new BigDecimal("125.00"), NacinPlacanja.T));
```

## Outcomes

| Situation | What happens |
|---|---|
| Porezna accepts the request and its signature is valid | `Rezultat` with `prihvacen() == true` |
| Porezna accepts the request, but its signature is missing or not trusted | `prihvacen() == false`, `prihvacenBezProvjerePotpisa() == true`: do not resend, check `potpisOdgovora()` |
| Porezna rejects the request (business error, e.g. `S009`) | `Rezultat` with `prihvacen() == false` and `greska()` |
| The request fails the XSD schema, or an amount has more than two decimals | `NeispravanZahtjevException`, nothing is sent |
| The UBL lacks mandatory fields | `UblException` with **all** errors found |
| Network, timeout, SOAP Fault, response that is not XML | `FiskalizacijaException` with HTTP status and raw response |
| Response without `idZahtjeva`, or with several response elements | `FiskalizacijaException` (possible attack or a broken intermediary) |
| Signing fails, e.g. a key that is neither RSA nor EC | `IllegalStateException` |
| A `null` argument | `NullPointerException` |

`Rezultat` always holds the raw signed request and response (`soapZahtjev`, `soapOdgovor`) for archiving and for
analysing rejected messages. The response signature check is returned as `PotpisOdgovora`
(`ISPRAVAN`, `NEISPRAVAN`, `NEPOUZDAN_CERTIFIKAT`, `NEDOSTAJE`). `prihvacen()` is `true` only with `ISPRAVAN`.

Behind a corporate forward proxy, set it with `Builder.proxy(ProxySelector.of(...))`.

The library keeps no state and no database. For reliable delivery use the outbox pattern: store the invoice and the
message in one transaction, send, store the response, and retry failed sends within the legal deadlines.

## Sending with your own HTTP client

`pripremi*` methods sign and validate a request without sending it, for example to send it through your own
HTTP client, proxy or queue. Hand the response back to `obradiOdgovor`, which runs the same checks as a normal call.

```java
PripremljeniZahtjev zahtjev = client.pripremiNaplatu(List.of(naplata));
HttpResponse<String> http = myHttpClient.post(zahtjev.soap());
Rezultat r = client.obradiOdgovor(zahtjev, http.statusCode(), http.body());
```

Send `zahtjev.soap()` unchanged, otherwise the signature is no longer valid, as an HTTP `POST` with the headers
`Content-Type: text/xml; charset=utf-8` and `SOAPAction: ""`.

## Checking an archived response

The response signature can be checked again later, for example during a tax audit, from the archived
`soapOdgovor` and `primljeno` of a `Rezultat`. The certificate chain is checked as of the time the response was
received, because the Porezna certificate may have expired since.

```java
PotpisOdgovora potpis = client.provjeriOdgovor(r.soapOdgovor(), r.primljeno());
```

## Fiscalization authorisations

`OvlastenjaFiskalizacije` (specification 2.0, chapter 6) returns the authorised OIBs for an OIB, or without one. The
list is available only with a valid response signature; `ovlasteniOibiBezProvjerePotpisa()` gives it regardless.

```java
List<String> ovlasteni = client.ovlastenjaFiskalizacije("12345678903").ovlasteniOibi();
```

## Received eRačun

For invoices you don't control there is lenient parsing: errors are collected and fields that could not be read
stay `null`.

```java
var greske = new ArrayList<String>();
Racun racun = UblParser.racun(xml, greske);
```

## Fiskalizacija 1.0 (B2C)

Invoices to consumers, and B2B invoices paid in cash or by card, are fiscalized with `B2cClient` in the
`io.github.mmatokovic.fiskalizacija.b2c` package, following technical specification v2.7 and schema f73.

```java
var client = B2cClient.builder(Okruzenje.TEST, potpisivac).build();

var racun = Racun.builder("12345678903", LocalDateTime.now(ZoneId.of("Europe/Zagreb")),
                new BrojRacuna("1", "POSL1", "1"), new BigDecimal("12.50"), NacinPlacanja.K, "12345678903")
        .pdv(List.of(new Porez(new BigDecimal("25.00"), new BigDecimal("10.00"), new BigDecimal("2.50"))))
        .build();

Rezultat r = client.racun(racun);
String qr = QrKod.poveznica(r, racun);   // with the JIR, or with the ZKI if there is no JIR
```

- The client computes the ZKI (`Zki.izracunaj`) unless the invoice already has one; it is in `r.zastKod()` either way.
- Without a JIR, give the customer the invoice with the ZKI and send it again later with `nakDost(true)`.
- Requests are signed with RSA-SHA256: the test environment rejects RSA-SHA1 since 1 July 2026, production from
  1 January 2027.
- `prihvacen()` is `true` only without errors and with a valid response signature, as in Fiskalizacija 2.0.

All operations of the specification are supported:

| Method | What it does |
|---|---|
| `racun` | fiscalizes an invoice, returns the JIR |
| `promijeniPodatkeRacuna` | changes the payment method and the buyer's OIB the same day; `null` OIB removes it |
| `promijeniNacPlac` | changes only the payment method; the specification will retire it |
| `napojnica` | reports a tip for a fiscalized invoice, at most two days later |
| `prijaviRadnoVrijeme`, `obrisiRadnoVrijeme`, `dohvatiRadnoVrijeme` | working hours of a business premises |
| `prijaviRadnoVrijemeZaPoslovnice` | working hours for up to 100 premises, with a result per premises in `poslovnice()` |
| `provjera` | checks an invoice without recording it; test environment only |
| `echo` | checks that the service is up |

## Spring Boot

`fiskalizacija-spring-boot-starter` configures `B2bClient` and `B2cClient` as beans in Spring Boot 4:

```xml
<dependency>
    <groupId>io.github.mmatokovic.fiskalizacija</groupId>
    <artifactId>fiskalizacija-spring-boot-starter</artifactId>
    <version>0.1.0</version>
</dependency>
```

```yaml
fiskalizacija:
  okruzenje: TEST                 # or PRODUKCIJA; without it nothing is configured
  certifikat: /etc/fina/app.p12   # or classpath:app.p12
  lozinka: ${FISK_P12_LOZINKA}
```

Other settings are `xsd-validacija`, and `adresa` and `timeout` (e.g. `30s`; a number alone is seconds) under `b2b`
and `b2c`. For a key from an HSM or a vault, define your own `Potpisivac` bean instead of `certifikat`. A
`B2bClientCustomizer` or `B2cClientCustomizer` bean sets the rest of the builder, e.g. a proxy, or `sslContext` for a
gateway whose certificate is not from FINA; your own `B2bClient` or `B2cClient` bean replaces the configured one.

## Test environments

The client only calls the SOAP services in `Okruzenje.TEST`. Porezna also runs two web portals:

- [LIPO](https://porezna.gov.hr/fiskalizacija/bezgotovinski-racuni/bezgotovinski-racuni-novosti/o/u-produkciji-web-aplikacija-lipo)
  (Lista identifikatora poreznih obveznika) has a test environment at `https://fiskalizacija-test.porezna-uprava.hr`,
  where OIB `02994650199` shows a test data set.
- The [conformance testing portal](https://porezna.gov.hr/fiskalizacija/bezgotovinski-racuni/bezgotovinski-racuni-novosti/o/pokrenut-portal-za-testiranje)
  (`https://pts.porezna-uprava.hr/`) is meant for access points and offers optional test scenarios for eRačun
  exchange, fiscalization and MPS. Access is granted through ePorezna.

## Open questions

The choices below follow the technical specifications; they still need confirming on the test environment:

1. Fiskalizacija 2.0 address: `https://cistest.apis-it.hr:8509/FiskalizacijaServiceEprod` (test) and
   `https://cis.porezna-uprava.hr:8509/FiskalizacijaService` (production), the same for eFiskalizacija and
   eIzvještavanje (specification 2.0, chapter 10).
2. Responses in both systems are signed by APIS IT's application certificate `fiskalcis` (test: `fiskalcistest`), not
   by the TLS certificate (2.0 chapter 9, 1.0 chapter 5). The test certificate carries OIB `02994650199`; the
   production one is assumed to as well. Otherwise set your own check with `Builder.potpisnikOdgovora(...)`.
3. `idZahtjeva` in a 2.0 response is generated by Porezna (chapter 5.7.1.1), so it is not compared with the request's
   `id`; `Rezultat` keeps both.
4. Requests are SOAP 1.1 with `Content-Type: text/xml; charset=utf-8`; the 2.0 specification requires SOAP 1.1 and
   WS-I but does not name the header.
5. XAdES signatures follow the specification's examples (SHA-512 certificate digest, `IssuerSerialV2`,
   `DataObjectFormat`); the text itself only requires XAdES-B.
6. The published 2.0 response examples are signed with RSA-SHA1, which the JDK's `secureValidation` rejects and which
   cannot be allowed for a single context. It is therefore off, and its relevant rules are checked explicitly:
   same-document references only, an allow-list of algorithms and transforms, RSA keys of at least 2048 bits and EC
   keys of at least 256.
7. B2C `prijaviRadnoVrijeme` is sent with the SOAPAction of `promijeniPodatkeRacuna`, as in the official WSDL v1.10.
8. `OvlastenjaFiskalizacije`: the specification does not say whose authorisations the list holds or what a request
   without `oib` returns. Its failed response example has an empty `ovlasteniOib` and no error code, which the XSD
   does not allow; such a response gives an empty list, and a SOAP Fault is a `FiskalizacijaException`.

Every taxpayer has a FINA certificate, so a valid chain alone is not enough. The OIB counts only where FINA puts it:
in organizationIdentifier (`HR02994650199` in `fiskalcistest`) or in serialNumber (`VATHR-18683136487.341` in
Porezna's TLS certificate), never elsewhere in the subject, part of which the certificate holder chooses.

## Out of scope

Creating a UBL eRačun and the buyer's ApplicationResponse, and exchanging eRačuni with the buyer. The library reads,
validates and fiscalizes an eRačun you already have, e.g. from your ERP or information intermediary.

## Modules and API

| Artifact | Contents |
|---|---|
| `fiskalizacija-core` | Fiskalizacija 2.0 and 1.0 messages, UBL parsing, signing; JDK only |
| `fiskalizacija-eracun` | eRačun validation against UBL XSD, EN 16931 and HR CIUS rules (uses phax phive-rules), and invoice totals by EN 16931 |
| `fiskalizacija-spring-boot-starter` | Spring Boot 4 auto-configuration of `B2bClient` and `B2cClient` |
| `fiskalizacija-examples` | runnable examples; not published |

`fiskalizacija-core` is the JPMS module `io.github.mmatokovic.fiskalizacija`. The public API is three packages:
`io.github.mmatokovic.fiskalizacija` (shared: `Potpisivac`, `Okruzenje`, `FinaCertifikati`, `Oib`, exceptions),
`io.github.mmatokovic.fiskalizacija.b2b` (Fiskalizacija 2.0: `B2bClient`, `UblParser` and the message data) and
`io.github.mmatokovic.fiskalizacija.b2c` (Fiskalizacija 1.0: `B2cClient`, `Zki`, `QrKod` and the message data). The module does not export
`io.github.mmatokovic.fiskalizacija.internal`, which may change without notice. Before 1.0.0 the public API may change
between minor versions (see [CHANGELOG.md](CHANGELOG.md)).

## Build

```bash
./mvnw verify        # Windows: mvnw.cmd verify
```

Tests need no network and no real certificate: they use the official Porezna uprava examples
(`src/test/resources/primjeri`) and a self-signed test certificate. The official eRačun examples are dated 2025,
while the message schema only allows issue dates from 2026-01-01, so the tests move them to 2026.

The test coverage report is in `fiskalizacija-core/target/site/jacoco/index.html`.

## Test environment

### Fina's public DEMO sample

Download the [RSA 3072 fiscalization DEMO sample](https://info.fina.hr/poslovni-digitalni-certifikati/poslovni-certifikati-za-fiskalizaciju/izdavanje-demo-aplikacijskog-certifikata-za-fiskalizaciju-s-duljinom-kljuca-rsa-3k) from Fina and use the password shown there. Keep the
`.p12` outside the repository. This sample can exercise certificate loading and request signing locally. Run the
live tests below only with a DEMO certificate and OIB authorised for the Porezna test system.

`FinaDemoLokalniIT` checks a B2B request and B2C ZKI without contacting CIS:

```bash
FISK_DEMO_P12=/outside/repo/demo.p12 FISK_DEMO_PASSWORD=... ./mvnw -pl fiskalizacija-core verify -Dit.test=FinaDemoLokalniIT
```

### Live tests

`B2bTestnoOkruzenjeIT` sends real messages to the Porezna uprava test environment: an issued eRačun followed by
a payment, a received eRačun followed by a rejection, and a supply without an eRačun. It needs a demo application
certificate (FINA Demo CA) and the OIB it was issued to; without them the tests are skipped.

`B2cTestnoOkruzenjeIT` does the same for Fiskalizacija 1.0 (`-Dit.test=B2cTestnoOkruzenjeIT`). Invoices and working
hours also need `FISK_OZN_POS_PR`, a business premises opened for the certificate's OIB on the test environment.

```bash
FISK_P12=/path/demo.p12 FISK_P12_LOZINKA=... FISK_OIB=... ./mvnw verify -Dit.test=B2bTestnoOkruzenjeIT
```

```powershell
$env:FISK_P12='C:\path\demo.p12'; $env:FISK_P12_LOZINKA='...'; $env:FISK_OIB='...'; .\mvnw.cmd verify "-Dit.test=B2bTestnoOkruzenjeIT"
```

## Examples

`fiskalizacija-examples` has runnable programs in `io.github.mmatokovic.fiskalizacija.primjeri`:

| Class | What it does |
|---|---|
| `ValidacijaERacuna` | validates an eRačun against UBL XSD, EN 16931 and HR CIUS; needs no certificate |
| `EvidentiranjeERacuna` | validates an issued eRačun and fiscalizes it on the test environment |
| `EvidentiranjeNaplate` | fiscalizes an issued eRačun, then its payment |
| `FiskalizacijaRacuna` | fiscalizes a Fiskalizacija 1.0 invoice and prints the JIR, ZKI and QR link; also needs `FISK_OZN_POS_PR` |

Each takes the path to an eRačun as an optional argument. Without it they use `primjer-eracun.xml` with the OIB
from `FISK_OIB`, a new invoice number and today's date. The fiscalization examples need the same variables as the
test environment above.

```bash
./mvnw install -DskipTests
./mvnw -pl fiskalizacija-examples exec:java -Dexec.mainClass=io.github.mmatokovic.fiskalizacija.primjeri.ValidacijaERacuna
```

See [CONTRIBUTING.md](CONTRIBUTING.md) to contribute and [SECURITY.md](SECURITY.md) to report a vulnerability.

## License

Apache License 2.0, see [LICENSE](LICENSE).

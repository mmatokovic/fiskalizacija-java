# Integration guide

[Quick start](../README.md) · [Hrvatski](guide-hr.md) · [Testing](#testing) · [Examples](#examples)

Use one client per configuration and close it on shutdown. The examples below use short-lived clients.
Use an authorised test certificate for calls to `Okruzenje.TEST`. Keep passwords and PKCS#12 files outside the repository.

The API uses the Croatian names from the official specification and XSD schemas (`Racun` = invoice,
`Naplata` = payment collection, `Odbijanje` = rejection, `Potpisivac` = signer), so it maps one to one to the
Porezna uprava documentation.

## B2B

Start with [EvidentiranjeERacuna](../fiskalizacija-examples/src/main/java/io/github/mmatokovic/fiskalizacija/primjeri/EvidentiranjeERacuna.java) for validation before sending.
The following fragment takes a `Path p12`, a `char[] lozinka` and the UBL invoice as `byte[] xml`.

```java
var potpisivac = Potpisivac.izP12(p12, lozinka);
try (var client = B2bClient.builder(Okruzenje.TEST, potpisivac).build()) {
    var r = client.evidentirajERacun(VrstaERacuna.IZLAZNI, UblParser.racun(xml));
    if (r.potpisOdgovora() != PotpisOdgovora.ISPRAVAN) {
        System.err.println("Provjerite status prije ponovnog slanja: " + r.potpisOdgovora());
    } else if (r.prihvacen()) {
        System.out.println(r.idZahtjeva());
    } else {
        var greska = r.greska();
        System.err.println(greska == null ? "Odbijeno bez opisa" : greska.sifra());
    }
}
```

With an open client, report payment using the invoice identifiers. No UBL file is needed.

```java
client.evidentirajNaplatu(new Naplata("1-P1-1", LocalDate.of(2026, 3, 1), "12345678903", "11111111119",
        LocalDate.of(2026, 3, 15), new BigDecimal("125.00"), NacinPlacanja.T));
```

## Outcomes

| Situation | What happens |
|---|---|
| Porezna accepts the request and its signature is valid | `Rezultat` with `prihvacen() == true` |
| The response reports acceptance but its signature is missing or untrusted | `prihvacen() == false`, `prihvacenBezProvjerePotpisa() == true`: do not resend, check `potpisOdgovora()` |
| Porezna rejects the request (business error, e.g. `S009`) | `Rezultat` with `prihvacen() == false` and an optional `greska()` |
| The request fails the XSD schema, or an amount has more than two decimals | `NeispravanZahtjevException`, nothing is sent |
| The UBL lacks mandatory fields | `UblException` with **all** errors found |
| Network, timeout, SOAP Fault, response that is not XML | `FiskalizacijaException` with HTTP status and raw response when available |
| Response without `idZahtjeva`, or with several response elements | `FiskalizacijaException` (possible attack or a broken intermediary) |
| Signing fails, e.g. a key that is neither RSA nor EC | `IllegalStateException` |
| A `null` argument | `NullPointerException` |

`Rezultat` always holds the raw signed request and response (`soapZahtjev`, `soapOdgovor`) for archiving and for
analysing rejected messages. The response signature check is returned as `PotpisOdgovora`
(`ISPRAVAN`, `NEISPRAVAN`, `NEPOUZDAN_CERTIFIKAT`, `NEDOSTAJE`). `prihvacen()` is `true` only with `ISPRAVAN`.

Response signature verification checks the signing certificate chain and signer identity. It does not check
revocation through CRLs or OCSP. For archived responses, `provjeriOdgovor` checks the chain at the supplied
receipt time. An `ISPRAVAN` result cannot establish whether the certificate was revoked at that time.

Log request IDs and error codes. Raw SOAP, validation details and service messages may contain OIBs.

Behind a corporate forward proxy, set it with `Builder.proxy(ProxySelector.of(...))`.

The SDK has no database. For reliable delivery, store the invoice and an outbox entry in one transaction.
Archive the request, response and receipt time. Reconcile uncertain outcomes before retrying.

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

The parser requires exactly one VAT total (BT-110) in the invoice currency. A valid endpoint ID cannot override an invalid Croatian OIB in CompanyID.

For invoices you don't control there is lenient parsing: errors are collected and fields that could not be read
stay `null`.

```java
var greske = new ArrayList<String>();
Racun racun = UblParser.racun(xml, greske);
```

## Validation results

The SDK currently uses HR CIUS 1.0.4. Release 0.3.0 will wait for PHIVE to publish 1.0.5 and for
tests to confirm that invoices and credit notes issued before 1 January 2027 still use 1.0.4,
while those issued on or after that date use 1.0.5.

On `main` (planned for 0.3.0), `ERacunValidator.validiraj(xml)` returns the selected HR CIUS version,
overall outcome and findings. The XSD layer validates both UBL 2.1 and the Croatian HRFISK20Data extension. Each `Nalaz` identifies its layer (`XML`, `OMOTNICA`, `XSD`, `EN_16931`,
`HR_CIUS` or `NEPOZNAT`), severity, rule, message and location.

```java
var rezultat = ERacunValidator.validiraj(xml);
System.out.println(rezultat.verzijaHrPravila());
System.out.println(rezultat.ishod());
rezultat.nalazi().forEach(n -> System.out.println(n.sloj() + " " + n.pravilo() + ": " + n.poruka()));
```

Only `ISPRAVAN` is a successful validation. `NEISPRAVAN` means the input fails a check;
`NEPOTPUN` means the engine could not establish validity. Never send an invoice as validated on that basis.
The HR rule version is null if parsing or envelope selection fails before a rule set is selected.
When a StandardBusinessDocument is used, parser and validator require the SBDH header and exactly one
direct Invoice or CreditNote payload. They do not validate header contents, delivery metadata or AS4 transport.
Local validation is not CIS acceptance or proof of delivery.

## B2C

See [FiskalizacijaRacuna](../fiskalizacija-examples/src/main/java/io/github/mmatokovic/fiskalizacija/primjeri/FiskalizacijaRacuna.java) for the complete example using
`io.github.mmatokovic.fiskalizacija.b2c` (v2.7, schema f73). A response may contain a JIR even when
`prihvacen()` is false. `QrKod.poveznica(r, racun)` uses the JIR only for confirmed acceptance and the ZKI otherwise.
For grouped working hours, check `poslovnice()` for details. Every returned entry must have confirmation without errors.

```java
var racun = Racun.builder("12345678903", LocalDateTime.now(ZoneId.of("Europe/Zagreb")),
                new BrojRacuna("1", "POSL1", "1"), new BigDecimal("12.50"), NacinPlacanja.K, "12345678903")
        .pdv(List.of(new Porez(new BigDecimal("25.00"), new BigDecimal("10.00"), new BigDecimal("2.50"))))
        .build();

try (var client = B2cClient.builder(Okruzenje.TEST, potpisivac).build()) {
    var r = client.racun(racun);
    if (r.prihvacen() && r.jir() != null) {
        System.out.println(QrKod.poveznica(r, racun));
    } else if (r.potpisOdgovora() != PotpisOdgovora.ISPRAVAN) {
        System.err.println("Provjerite status računa: " + r.potpisOdgovora());
    } else {
        System.err.println("Provjerite odgovor: " + r.greske());
    }
}
```

- The client computes the ZKI (`Zki.izracunaj`) unless the invoice already has one; it is in `r.zastKod()` either way.
- `nakDost(true)` marks subsequent delivery. Check the original outcome and any errors before using it.
- Requests are signed with RSA-SHA256: the test environment rejects RSA-SHA1 since 1 July 2026, production from
  1 January 2027.
- `prihvacen()` is `true` only without errors and with a valid response signature, as in Fiskalizacija 2.0.

### B2C operations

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

Start with the [basic configuration](../README.md#spring-boot). The `xsd-validacija` switch applies to both clients.
Set `adresa` and `timeout` (default `30s`) independently under `b2b` and `b2c`.

- For a key in an HSM or vault, supply a `Potpisivac` bean in place of `certifikat`.
- Use `B2bClientCustomizer` or `B2cClientCustomizer` to configure a proxy or a custom `sslContext`.
- A `B2bClient` or `B2cClient` bean overrides the corresponding auto-configured client.

## Testing

On 31 December 2026, B2C `echo` returned the requested text. With Fina’s public DEMO sample,
B2B `ovlastenjaFiskalizacije()` without an OIB and B2C `provjera` both returned HTTP 200 with verified
response signatures. The latter returned `v100`. These checks did not register any invoices.

Full testing with an authorised business certificate is optional for 1.0.0. If you run the live tests
below, share only redacted results.

With `Okruzenje.TEST` the client calls the test SOAP services. Porezna also runs two web portals:

- [LIPO](https://porezna.gov.hr/fiskalizacija/bezgotovinski-racuni/bezgotovinski-racuni-novosti/o/u-produkciji-web-aplikacija-lipo)
  (Lista identifikatora poreznih obveznika) has a test environment at `https://fiskalizacija-test.porezna-uprava.hr`,
  where OIB `02994650199` shows a test data set.
- The [conformance testing portal](https://porezna.gov.hr/fiskalizacija/bezgotovinski-racuni/bezgotovinski-racuni-novosti/o/pokrenut-portal-za-testiranje)
  (`https://pts.porezna-uprava.hr/`) is meant for access points and offers optional test scenarios for eRačun
  exchange, fiscalization and MPS. Access is granted through ePorezna.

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
certificate (FINA Demo CA) and the OIB it was issued to; setting `FISK_P12` enables the live tests.

`B2cTestnoOkruzenjeIT` exercises Fiskalizacija 1.0 (`-Dit.test=B2cTestnoOkruzenjeIT`). Invoices and working
hours also need `FISK_OZN_POS_PR`, a business premises opened for the certificate's OIB on the test environment.

```bash
FISK_P12=/path/demo.p12 FISK_P12_LOZINKA=... FISK_OIB=... ./mvnw -pl fiskalizacija-core verify -Dit.test=B2bTestnoOkruzenjeIT
```

```powershell
$env:FISK_P12='C:\path\demo.p12'; $env:FISK_P12_LOZINKA='...'; $env:FISK_OIB='...'; .\mvnw.cmd -pl fiskalizacija-core verify "-Dit.test=B2bTestnoOkruzenjeIT"
```

## Examples

`fiskalizacija-examples` has runnable programs in `io.github.mmatokovic.fiskalizacija.primjeri`:

| Class | What it does |
|---|---|
| [`ValidacijaERacuna`](../fiskalizacija-examples/src/main/java/io/github/mmatokovic/fiskalizacija/primjeri/ValidacijaERacuna.java) | validates an eRačun against UBL XSD, EN 16931 and HR CIUS; needs no certificate |
| [`EvidentiranjeERacuna`](../fiskalizacija-examples/src/main/java/io/github/mmatokovic/fiskalizacija/primjeri/EvidentiranjeERacuna.java) | validates an issued eRačun and fiscalizes it on the test environment |
| [`EvidentiranjeNaplate`](../fiskalizacija-examples/src/main/java/io/github/mmatokovic/fiskalizacija/primjeri/EvidentiranjeNaplate.java) | fiscalizes an issued eRačun, then reports payment only after confirmed acceptance |
| [`FiskalizacijaRacuna`](../fiskalizacija-examples/src/main/java/io/github/mmatokovic/fiskalizacija/primjeri/FiskalizacijaRacuna.java) | fiscalizes a Fiskalizacija 1.0 invoice and prints the JIR, ZKI and QR link; also needs `FISK_OZN_POS_PR` |

`ValidacijaERacuna` reads a file or the unmodified bundled invoice. The two B2B examples accept a file
or substitute `FISK_OIB`, a new number and today’s date in the sample. The B2C example builds its own invoice.
The three sending examples use the live test settings above.

Run the validator in a separate JVM from the repository root.

```bash
./mvnw install -DskipTests
./mvnw -pl fiskalizacija-examples exec:exec
```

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

## API packages

`fiskalizacija-core` is the JPMS module `io.github.mmatokovic.fiskalizacija`. The public API is three packages:
`io.github.mmatokovic.fiskalizacija` (shared: `Potpisivac`, `Okruzenje`, `FinaCertifikati`, `Oib`, exceptions),
`io.github.mmatokovic.fiskalizacija.b2b` (Fiskalizacija 2.0: `B2bClient`, `UblParser` and the message data) and
`io.github.mmatokovic.fiskalizacija.b2c` (Fiskalizacija 1.0: `B2cClient`, `Zki`, `QrKod` and the message data). The module does not export
`io.github.mmatokovic.fiskalizacija.internal`, which may change without notice. Before 1.0.0 the public API may change
between minor versions (see [CHANGELOG.md](../CHANGELOG.md)).

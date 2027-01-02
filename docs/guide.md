# Integration guide

[Quick start](../README.md) · [Hrvatski](guide-hr.md) · [Testing](#testing) · [Examples](#examples)

Use one client per configuration and close it on shutdown. The examples below use short-lived clients.
Use an authorised test certificate for calls to `Okruzenje.TEST`. Keep passwords and PKCS#12 files outside the repository.

The API uses the Croatian names from the official specification and XSD schemas (`Racun` = invoice,
`Naplata` = payment collection, `Odbijanje` = rejection, `Potpisivac` = signer), so it maps one to one to the
Porezna uprava documentation.

## Migrating from 0.2.0 to 0.3.0

Use Java 21 or later to build and run the application. Align all SDK module versions.
For UBL generation and validation, add just `fiskalizacija-eracun`.

The old constructors remain available. When recompiling, update record patterns or switch to
accessors, for example `if (value instanceof RezultatValidacije r && r.ispravan())`.

| Record | Component count | New components |
|---|---|---|
| `Nalaz` | 4 → 5 | `sloj` |
| `RezultatValidacije` | 1 → 3 | `verzijaHrPravila`, `ishod` |
| `OvlastenjaFiskalizacije` | 7 → 8 | `greska` |
| `FiskalizacijaProperties` | 6 → 7 | `alias` after `lozinka` |

Persist and restore all three validation result components. If only findings are available, use
`RezultatValidacije.sazmiNalaze(nalazi)`. Like the deprecated one-argument constructor, it returns
`NEISPRAVAN` for findings with errors and `NEPOTPUN` otherwise.

## B2B

This guide tracks `main`. See the [0.2.0 documentation](https://github.com/mmatokovic/fiskalizacija-java/blob/v0.2.0/README.md)
 for released behaviour. XSD checks are enabled by default, including preparation. Disabling them with
 `xsdValidacija(false)` bypasses schema checks. Production overrides require HTTPS.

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
var naplataRezultat = client.evidentirajNaplatu(new Naplata("1-P1-1", LocalDate.of(2026, 3, 1), "12345678903", "11111111119",
        LocalDate.of(2026, 3, 15), new BigDecimal("125.00"), NacinPlacanja.T));

if (naplataRezultat.potpisOdgovora() != PotpisOdgovora.ISPRAVAN) {
    System.err.println(naplataRezultat.potpisOdgovora());
} else {
    System.out.println(naplataRezultat.prihvacen());
}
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

Use a TEST client here. Import `java.net.http.*`, `java.time.Duration`, `java.io.IOException`,
`java.nio.charset.StandardCharsets` and `java.util.List`. Handle I/O and interruption in the caller.
The streaming example caps bytes. The request timeout does not bound subsequent stream reads on JDK 21.
For a deadline covering the body use `client.posalji(zahtjev)`.

Prepared objects are in-memory and environment-specific. After restart reconcile before preparing again.
A timeout, malformed response or unverified signature leaves delivery uncertain. Keep both the local ID and
the CIS ID for support. CIS may return a different ID. An empty authorisation list proves no permission.

`pripremi*` methods sign and optionally validate a request without sending it, for example to send it through your own
HTTP client, proxy or queue. Hand the response back to `obradiOdgovor`, which runs the same checks as a normal call.

```java
var okruzenje = Okruzenje.TEST;
var zahtjev = client.pripremiNaplatu(List.of(naplata));
var timeout = Duration.ofSeconds(30);
var post = HttpRequest.newBuilder(okruzenje.adresaB2b())
        .timeout(timeout)
        .header("Content-Type", "text/xml; charset=utf-8")
        .header("SOAPAction", "\"\"")
        .POST(HttpRequest.BodyPublishers.ofString(zahtjev.soap()))
        .build();
try (var http = HttpClient.newBuilder().sslContext(FinaCertifikati.sslContext(okruzenje))
        .connectTimeout(timeout).build()) {
    var odgovor = http.send(post, HttpResponse.BodyHandlers.ofInputStream());
    try (var in = odgovor.body()) {
        int limit = 10 * 1024 * 1024;
        byte[] xml = in.readNBytes(limit + 1);
        if (xml.length > limit) throw new IOException("SOAP > 10 MiB");
        var r = client.obradiOdgovor(zahtjev, odgovor.statusCode(), new String(xml, StandardCharsets.UTF_8));
        System.out.println(r.prihvacen());
    }
}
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

On `main`, every non-empty `ovlasteniOib` must contain exactly 11 digits. One malformed entry rejects
the entire response with `FiskalizacijaException`. This checks format only. An empty entry in the official
failure example still yields an empty list. Never infer permission from an empty result.

On `main`, check the signature before using `greska()`. A signed service rejection such as `S003` is a
result with a service error. Calling `ovlasteniOibi()` on that result or an unverified response throws
`IllegalStateException`. Use `ovlasteniOibiBezProvjerePotpisa()` for diagnostics only. A response mixing a
service rejection and an OIB list raises `FiskalizacijaException`.

On `main`, B2B responses must use plain text for `idZahtjeva` and `prihvacenZahtjev`.
The service ID must be a UUID matching the schema. An invalid UUID or a nested element raises
`FiskalizacijaException` even if the response signature verifies.

```java
var rezultat = client.ovlastenjaFiskalizacije();
if (rezultat.potpisOdgovora() != PotpisOdgovora.ISPRAVAN) {
    System.err.println(rezultat.potpisOdgovora());
} else if (rezultat.greska() != null) {
    System.err.println(rezultat.greska().sifra());
} else {
    List<String> ovlasteni = rezultat.ovlasteniOibi();
}
```

## Received eRačun

On `main`, strict reading rejects repeated single-value fields such as the invoice number, issue date,
document type, supplier and customer. Tolerant reading records the ambiguity and leaves the affected value
null. Correct the source before preparing a request. Legitimate lists such as invoice lines remain supported.

Each document-level `cac:AllowanceCharge` requires exactly one `cbc:ChargeIndicator`. It and the optional
`cbc:CopyIndicator` accept only `true`, `false`, `1` or `0`. Tolerant reading reports invalid indicators,
skips unclassifiable allowances or charges and defaults an invalid copy flag to `false`.

The parser requires exactly one VAT total (BT-110) in the invoice currency. For sellers outside the VAT
system it reads the OIB from `CompanyID` under `FRE` (BT-32), even with a GLN endpoint (`0088`).
An OIB endpoint (`9934`) must match the supplied Croatian tax identifier.

For invoices you don't control there is lenient parsing: errors are collected and fields that could not be read
stay `null`.

```java
var greske = new ArrayList<String>();
Racun racun = UblParser.racun(xml, greske);
```

## Generating UBL

On `main`, `fiskalizacija-eracun` generates unsigned UBL 2.1 invoices (P1, 380) in EUR for two
Croatian VAT payers. Supply two `ERacun.Stranka` instances, an `ERacun.Operater` and the seller's IBAN.
The basic example uses category S at 5%, 13% or 25% or category Z at 0%.
Validate the bytes before exchange.

```java
var stavka = StavkaRacuna.sPdv("Proizvod", BigDecimal.ONE, "H87",
        new BigDecimal("100.00"), BigDecimal.valueOf(25), "62.20.20");
var racun = new ERacun("1-P1-1", LocalDate.of(2026, 12, 1), LocalTime.NOON,
        LocalDate.of(2026, 12, 31), null, izdavatelj, primatelj, operater,
        new ERacun.Placanje(iban, "Opis plaćanja", "HR00 123456"), List.of(stavka));
byte[] xml = UblGenerator.generiraj(racun);
var rezultat = ERacunValidator.validiraj(xml);
if (rezultat.ispravan()) {
    var podaci = UblParser.racun(xml);
}
```

For zero-rated lines, use `KategorijaPdv.Z` with `UblGenerator.generiraj`. You can combine
them with category S lines. The generator writes `HR:Z` without an exemption reason.

```java
var proizvod = new StavkaRacuna("Proizvod", BigDecimal.ONE, "H87",
        new BigDecimal("100.00"), null, KategorijaPdv.Z, BigDecimal.ZERO, "62.20.20");
```

For an exempt supply (category E), use the same exemption reason for all lines. The generator
writes it to each line, the VAT breakdown and the `HRFISK20Data` extension. For a VAT-registered
seller, use `generirajOslobodeniRacun` to retain the seller's VAT ID and scheme `VAT`.

```java
var usluga = new StavkaRacuna("Usluga", BigDecimal.ONE, "H87",
        new BigDecimal("100.00"), null, KategorijaPdv.E, null, "62.20.20");
var dokument = new ERacun("1-P1-1", LocalDate.of(2026, 12, 1), LocalTime.NOON,
        LocalDate.of(2026, 12, 31), null, izdavatelj, primatelj, operater,
        new ERacun.Placanje(iban, null, null), List.of(usluga));
byte[] xml = UblGenerator.generirajOslobodeniRacun(dokument, razlogOslobodenja);
```

For a seller outside the VAT system, call
`UblGenerator.generirajZaIzdavateljaIzvanPdv(dokument, razlogOslobodenja)` instead.
This uses the seller's OIB with scheme `FRE`. Both methods assume a VAT-registered buyer.

For reverse charge, use `KategorijaPdv.AE` and `BigDecimal.ZERO` on every line.
Supply one reason for the VAT breakdown. [IzradaERacuna](../fiskalizacija-examples/src/main/java/io/github/mmatokovic/fiskalizacija/primjeri/IzradaERacuna.java)
takes a new XML file path as its only argument. Replace the sample IBAN and reason before use.

With Spring Boot, add `fiskalizacija-eracun` alongside the starter and enable the B2B client.
This service signs the fiscalization request locally. It sends nothing.

```java
@Service
record IzlazniRacuni(B2bClient klijent) {
    PripremljeniZahtjev pripremi(ERacun racun, String razlog) {
        byte[] xml = UblGenerator.generirajPrijenosPorezneObveze(racun, razlog);
        var rezultat = ERacunValidator.validiraj(xml);
        if (!rezultat.ispravan()) {
            throw new IllegalArgumentException(rezultat.nalazi().toString());
        }
        return klijent.pripremiERacun(VrstaERacuna.IZLAZNI, List.of(UblParser.racun(xml)));
    }
}
```

Create a fresh `UblGenerator.za(racun)` per document, chain options and call `generiraj()`.

| Use case | Options |
| --- | --- |
| Out of scope (O), cash accounting | `neoporezivo(razlog)`, `obracunPoNaplati()` |
| Advance (386), reversal (384) | `predujam()`, `stornoPredujma(prethodni)`. Both are fully paid. Use negative quantities for reversals. |
| Credit note (381), final invoice (380) | `odobrenje(prethodni)`, `konacniRacun(prethodni, predujam)`. The advance must stay positive after any `placeniIznos` call. Add further references with `prethodniRacun(referenca)`. |
| Allowances and charges | `popust`, `trosak` on S/Z documents or `popustStavke`, `trosakStavke` with a one-based line number |
| Special charges on S/Z documents | Combine `neoporezivaNaknada`, `povratnaNaknada` and `porezNaPotrosnju`. Use `leasing` for PPMV and `povratnaNaknadaNaStavci` for one separate line. |
| Additional data | `poslovnaJedinicaPrimatelja`, `narudzbenica`, `ugovor`, `razdoblje`, `prilog` |

The generator tests write XML to `fiskalizacija-eracun/target/ubl`. They use corrected OIBs,
2026 dates for HR CIUS 1.0.4 and a sample KPD code missing from the leasing fixture.

### Rejection response

On `main`, the buyer can generate a [Croatian ApplicationResponse](https://porezna.gov.hr/fiskalizacija/api/dokumenti/206)
for the seller using the same `Odbijanje` as for CIS reporting. The fourth argument, if supplied,
is the seller's business unit code. Delivery and `B2bClient.evidentirajOdbijanje` are separate calls.
`ERacunValidator` accepts Invoice and CreditNote only.

```java
var odbijanje = new Odbijanje("123-1-1", LocalDate.of(2026, 7, 10),
        "12345678903", "11111111119", LocalDate.of(2026, 7, 13),
        VrstaRazlogaOdbijanja.U, "Pogrešan iznos PDV-a");
byte[] odgovor = UblOdgovor.odbij("789", LocalTime.of(15, 14, 35), odbijanje);
```

## Validation results

`UblParser` maps fields. It requires one BT-5 and checks currencyID and decimal syntax for mapped amounts.
Tolerant reading records errors and leaves affected amounts null. A separate accounting VAT total is allowed.
Use the validator for full rule checks. Read `verzijaHrPravila()` from the result for each document.
`Iznosi.izracunaj` excludes document-level allowances, charges and separate payable rounding.

On `main`, issue dates from 1 January 2027 use XSD and EN checks only. The result has a null HR version
and an HR warning. The outcome is `NEPOTPUN` unless errors make it `NEISPRAVAN`.
Release 0.3.0 will wait for PHIVE to publish 1.0.5 and for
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

On `main`, use the dedicated result for a TEST check. The original `provjera` method remains available.
Both send one request. Pick one per check. `GRESKE` includes service errors, so inspect the codes.

```java
var provjera = client.provjeriRacun(racun);
switch (provjera.ishod()) {
    case ISPRAVAN -> System.out.println("v100");
    case GRESKE -> provjera.greske().forEach(g -> System.err.println(g.sifra()));
    case NEPOTVRDEN -> System.err.println(provjera.odgovor().potpisOdgovora());
}
```

`odgovor()` retains all original codes. `greske()` omits v100 and throws for an unverified signature.

`echo` checks connectivity. In TEST, `client.provjera(racun).provjeraIspravna()` requires a verified signature
and only v100. It leaves `prihvacen()` false. Registration requires a verified response with a valid JIR.
Preserve the original ZKI when resubmitting, especially after key rotation. For mixed groups inspect
`poslovnice()` and reconcile individually. Missing or substituted premises cause `FiskalizacijaException`.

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

CIS may return HTTP 500 with only a header, service errors (`sXXX`) and signature. For invoice checks
and working-hours lookup the SDK preserves these errors even without `Racun` or `PoslovniProstor`.
Check `potpisOdgovora()` before using raw errors. A signed `s002` gives `RezultatProvjere.Ishod.GRESKE`.
An unverified response gives `NEPOTVRDEN`. A `vXXX` result without the invoice remains invalid.

The SDK rejects payment method `T` with a recipient OIB before sending
(`IllegalArgumentException`, s013/181). When switching to `T`, clear the OIB with
`promijeniPodatkeRacuna(racun, NacinPlacanja.T, null)`.

Both TEST check methods compare the entire returned `Racun` with the original, including taxes,
fees and optional fields. A positive v100 also requires a matching message ID.
Each result must have one code and message in the f73 namespace. The service uses vXXX in addition to
the sXXX codes defined in the schema.

Working-hours lookup checks the returned OIB and premises code and parses calendar dates strictly.
A mismatch, malformed check or impossible date raises `FiskalizacijaException`. Inspect the HTTP status
and securely retained SOAP response. These checks also run with request XSD validation disabled.

| Method | What it does |
|---|---|
| `racun` | fiscalizes an invoice, returns the JIR |
| `promijeniPodatkeRacuna` | changes the payment method and the buyer's OIB the same day; `null` OIB removes it |
| `promijeniNacPlac` | changes only the payment method; the specification will retire it |
| `napojnica` | reports a tip for a fiscalized invoice, at most two days later |
| `prijaviRadnoVrijeme`, `obrisiRadnoVrijeme`, `dohvatiRadnoVrijeme` | working hours of a business premises |
| `prijaviRadnoVrijemeZaPoslovnice` | working hours for up to 100 premises, with a result per premises in `poslovnice()` |
| `provjeriRacun`, `provjera` | checks an invoice without recording it; test environment only |
| `echo` | checks that the service is up |

## Spring Boot

B2C requires RSA. B2B supports RSA or EC. Without an alias, `izP12` requires exactly one private key.
Set `fiskalizacija.alias=fiskalizacija` or supply a custom `Potpisivac` bean. Use the same password for the store and key.

```java
var potpisivac = Potpisivac.izP12(p12, lozinka, "fiskalizacija");
```

Use a `Path` or an `InputStream` for `p12`. Close streams you supply. A missing, blank or certificate-only
alias fails with `IllegalArgumentException`. There is no fallback to another key.

For one client or independent
keys, omit `fiskalizacija.okruzenje` and define the desired client beans manually. Spring closes them at
shutdown. After replacing a key, recreate clients and let outstanding calls finish before closing old clients.

Start with the [basic configuration](../README.md#spring-boot). The `xsd-validacija` switch applies to both clients.
Set `adresa` and `timeout` (default `30s`) independently under `b2b` and `b2c`.

- For a key in an HSM or vault, supply a `Potpisivac` bean in place of `certifikat`.
- Use `B2bClientCustomizer` or `B2cClientCustomizer` to configure a proxy or a custom `sslContext`.
- A `B2bClient` or `B2cClient` bean overrides the corresponding auto-configured client.

## Testing

On 31 December 2026, B2C `echo` returned the requested text. With Fina’s public DEMO sample,
B2B `ovlastenjaFiskalizacije()` without an OIB and B2C `provjera` both returned HTTP 200 with verified
response signatures. The latter returned `v100`. These checks did not register any invoices.

Later that day, the same public Fina DEMO sample received signed HTTP 500 responses. B2C invoice check
and working-hours lookup returned `s002`. B2B authorisations without an OIB returned `S003`.
All three response signatures verified. CIS rejected the request certificate. The codes do not identify
the exact cause. These calls confirm error handling only. The earlier v100 predates the stricter checks.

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

**Offline only.** Fina revoked FISKAL 102 (serial `14196F056809DFA2EA484C8000F5AB6E`) on 31 December 2026
at 13:03:55 CET. The [signed CRL](https://www.fina.hr/finadigicert/certifikati-za-testiranje-i-demonstraciju/liste-opozvanih-demo-certifikata) and OCSP both report `keyCompromise`.
Do not use this serial for CIS TEST. Local signing does not check revocation.
The live B2C invoice check requires a verified signature and an isolated `v100`. The working-hours test
requires acceptance. A signed `s002` fails both tests.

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
| [`EvidentiranjeNaplate`](../fiskalizacija-examples/src/main/java/io/github/mmatokovic/fiskalizacija/primjeri/EvidentiranjeNaplate.java) | requires the XML of an already registered invoice and reports full payment only |
| [`FiskalizacijaRacuna`](../fiskalizacija-examples/src/main/java/io/github/mmatokovic/fiskalizacija/primjeri/FiskalizacijaRacuna.java) | fiscalizes a Fiskalizacija 1.0 invoice and prints the JIR, ZKI and QR link; also needs `FISK_OZN_POS_PR` |

`ValidacijaERacuna` reads a file or the unmodified bundled invoice. `EvidentiranjeERacuna` accepts a file
or substitutes `FISK_OIB`, a new number and today’s date in the sample. The B2C example builds its own invoice.
The three sending examples use the live test settings above.

Run the validator in a separate JVM from the repository root.

```bash
./mvnw install -DskipTests
./mvnw -pl fiskalizacija-examples exec:exec
```

## Operation matrix

Local checks use a mock service. The example column identifies official material used in those tests.
The TEST column records calls observed on 31 December 2026. ✓ means a verified response signature.
A dash means no evidence claimed. No production calls were made.

| API | Operation | Official example | Mock | CIS TEST |
|---|---|---|---|---|
| B2B | `evidentirajERacun` | UBL | yes | — |
| B2B | `evidentirajIsporukuZaKojuNijeIzdanERacun` | UBL | yes | — |
| B2B | `evidentirajNaplatu` | rejection | yes | — |
| B2B | `evidentirajOdbijanje` | — | yes | — |
| B2B | `ovlastenjaFiskalizacije(oib)` | response | yes | — |
| B2B | `ovlastenjaFiskalizacije()` | response | yes | 200 ✓ / 500 ✓ S003 |
| B2C | `echo` | — | yes | echo |
| B2C | `provjeriRacun / provjera` | adapted XML | yes | 200 ✓ v100 / 500 ✓ s002 |
| B2C | `racun` | request and response | yes | — |
| B2C | `promijeniNacPlac` | — | yes | — |
| B2C | `promijeniPodatkeRacuna` | — | yes | — |
| B2C | `napojnica` | — | yes | — |
| B2C | `prijaviRadnoVrijeme` | request | yes | — |
| B2C | `obrisiRadnoVrijeme` | — | yes | — |
| B2C | `dohvatiRadnoVrijeme` | response | yes | 500 ✓ s002 |
| B2C | `prijaviRadnoVrijemeZaPoslovnice` | response | yes | — |

The live v100 check used `provjera`. The typed method delegates to it.

## Troubleshooting

| Symptom | Action |
|---|---|
| PKCS#12 fails before sending | Check the password and private key alias locally. Use `keytool -list -keystore file.p12 -storetype PKCS12` and enter the password at the prompt. |
| TLS handshake fails | Verify the endpoint, hostname, clock, CA chain and proxy. The server TLS certificate is distinct from the XML signer. |
| `NEPOUZDAN_CERTIFIKAT` | Check TEST versus production, signer CN and OIB, validity and intermediates. Reconcile before resending. Keep signer verification enabled. |
| `NEDOSTAJE` or `NEISPRAVAN` | Preserve the original XML securely. Check for gateway rewrites. Withhold the JIR and reconcile. |
| Timeout or `httpStatus() == 0` | Delivery may have succeeded. Persist the original identifiers and ZKI. Check the service record before retrying. |
| SOAP Fault or malformed reply | Catch `FiskalizacijaException`. Save status and raw reply securely. Share only redacted details with support. |
| HTTP 500 and S001 on B2B `?wsdl` | The observed GET returned a signed service error. Use the documented SOAP POST endpoint. This GET cannot diagnose a signing failure. |
| Mixed premises results | Verify the signature and match `poslovnice()` by `oznPosPr`. Reconcile missing results and retry only confirmed failures after correction. |

## Open questions

1. Fiskalizacija 2.0 address: `https://cistest.apis-it.hr:8509/FiskalizacijaServiceEprod` (test) and
   `https://cis.porezna-uprava.hr:8509/FiskalizacijaService` (production), the same for eFiskalizacija and
   eIzvještavanje (specification 2.0, chapter 10).
2. The [published certificates](https://porezna.gov.hr/fiskalizacija/gotovinski-racuni/tehnicki-podaci/o/certifikati-za-preuzimanje)
   identify the production signer as `fiskalcis` (Ministry of Finance, OIB `18683136487`). TEST uses
   `fiskalcistest` (APIS IT, OIB `02994650199`). The server TLS certificate has a different purpose.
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

The signer must match both CN and OIB as well as a trusted chain. Check new certificates before rotation.
For archived responses, confirm the signer identity applicable at receipt. Never disable signer checks.

## API packages

`fiskalizacija-core` is the JPMS module `io.github.mmatokovic.fiskalizacija`. The public API is three packages:
`io.github.mmatokovic.fiskalizacija` (shared: `Potpisivac`, `Okruzenje`, `FinaCertifikati`, `Oib`, exceptions),
`io.github.mmatokovic.fiskalizacija.b2b` (Fiskalizacija 2.0: `B2bClient`, `UblParser` and the message data) and
`io.github.mmatokovic.fiskalizacija.b2c` (Fiskalizacija 1.0: `B2cClient`, `Zki`, `QrKod` and the message data). The module does not export
`io.github.mmatokovic.fiskalizacija.internal`, which may change without notice. Before 1.0.0 the public API may change
between minor versions (see [CHANGELOG.md](../CHANGELOG.md)).

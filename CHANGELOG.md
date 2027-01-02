# Changelog

The format follows [Keep a Changelog 1.1.0](https://keepachangelog.com/en/1.1.0/)
([hrvatski](https://keepachangelog.com/hr/1.1.0/), [izvor prijevoda](https://github.com/olivierlacan/keep-a-changelog/blob/main/source/hr/1.1.0/index.html.haml)).
Versions follow [Semantic Versioning](https://semver.org/spec/v2.0.0.html). Before 1.0.0 the public API may change
between minor versions.

## [Unreleased]

### Fixed
- B2C expects `p005` for invoice data changes and `p004` for working-hours deletion.
- B2C TEST checks compare the full returned invoice, including taxes and the recipient OIB.
- B2C rejects payment method `T` with a recipient OIB before sending (s013/181).
- `UblParser` reads the seller's `FRE` tax ID (BT-32) and rejects conflicting OIBs.
- B2B responses require a schema-compliant service UUID. TEST examples use a sample IBAN.
- Consumption tax base amounts are serialized with two decimal places.
- Standalone Maven consumers can generate invoices and ApplicationResponse with just `fiskalizacija-eracun`.
- Final invoices reject zero or negative advances even after a later `placeniIznos` call.
- `RezultatValidacije.sazmiNalaze` and the deprecated findings-only constructor report incomplete
  validation when there are no errors. [Migration guide](docs/guide.md#migrating-from-020-to-030)
- The sending examples require successful validation. `EvidentiranjeNaplate` now requires an
  already registered invoice file and only reports payment.
- `ERacun`, its nested records and `PrijenosSredstava` omit sensitive fields from `toString()`.
- Documents issued from 1 January 2027 skip HR CIUS 1.0.4. Until the matching rules are available,
  XSD and EN errors still fail validation and other results are incomplete.

### Added
- Spring Boot accepts `fiskalizacija.alias` to select a PKCS#12 private key.
- `UblOdgovor.odbij` creates a Croatian UBL ApplicationResponse from an existing `Odbijanje`.
- `UblGenerator` supports multiple previous invoice references and multiple special charges.
- `UblGenerator` supports reverse charge (AE), out-of-scope supplies (O), cash accounting,
  advances, reversals, final invoices and credit notes.
- `UblGenerator.za` supports line and document allowances and charges, Croatian fees,
  leasing, buyer units, order and contract references, billing periods and attachments.
- `IzradaERacuna` generates, validates and parses a reverse charge invoice locally.
- `UblGenerator.generiraj` supports zero-rated lines (`Z`, `HR:Z`) alone or alongside standard VAT rates.
- `UblGenerator.generirajOslobodeniRacun` supports VAT-exempt supplies by VAT-registered sellers.
- `UblGenerator` in `fiskalizacija-eracun` creates unsigned UBL 2.1 invoices for domestic
  EUR credit transfers with 5%, 13% or 25% VAT. Sellers outside the VAT system can use
  `generirajZaIzdavateljaIzvanPdv` to include the `HRFISK20Data` extension.
- `B2cClient.provjeriRacun` returns a dedicated `RezultatProvjere` for TEST checks. The original
  `provjera` method still exposes the raw response. Blank codes and repeated v100 are rejected.
- `Potpisivac.izP12` accepts a private key alias for both paths and streams.
- B2C `provjeraIspravna()` checks for a signed, isolated v100 result without implying registration.
- Validation findings identify the layer; results include the selected HR CIUS version and an explicit
  valid, invalid or incomplete outcome.

### Changed
- Require HTTPS for production endpoints and restrict B2C invoice checks to TEST.
- Reject cross-environment prepared requests, multiple PKCS#12 private keys and successful validation results containing errors.
- The README now links to separate [English](docs/guide.md) and [Croatian](docs/guide-hr.md) integration guides.
- The minimum Java version for all modules is now 21 (breaking change).
- Update PHIVE rules to 5.1.4 and PHIVE to 13.0.3; HR CIUS validation still selects 1.0.4.

### Fixed
- Reject nested B2B request IDs and acceptance flags, and invalid or ambiguous UBL charge and copy indicators.
- Check the payment method, operator OIB and numbering sequence in echoed B2C invoices.
- Require business success in the live B2C invoice check and working-hours tests. Document the revocation
  of the public FISKAL 102 sample used for offline signing.
- Preserve B2C service errors such as `s002` without an echoed invoice or premises. Successful responses still
  require the original business identifiers.
- Expose B2B authorisation service errors such as `S003` through `OvlastenjaFiskalizacije.greska()`.
  `ovlasteniOibi()` throws on service errors. The record gains a component and retains its previous constructor.
  Update record patterns that destructure it.
- Check the returned premises and taxpayer against working-hours requests and reject impossible dates.
- Match B2C invoice checks to the submitted invoice and reject ambiguous codes or namespaces.
- Reject ambiguous UBL identifiers, dates, types and parties. Tolerant parsing reports the affected fields.
- Reject malformed non-empty OIBs in B2B authorisation lists.
- Check the currency and decimal syntax of mapped UBL amounts. Reject ambiguous document currencies.
- Require a single SOAP payload in the operation namespace, including during B2B archive verification.
- Check B2C confirmation codes, JIR format and returned premises against the request.
- Reject missing, invalid or duplicate B2B acceptance flags. Require confirmation for every returned B2C premises record.
- Validate QR identifiers and use the ZKI when the response does not confirm acceptance with a valid signature.
- Require one VAT total in the document currency and report invalid Croatian CompanyID values even when EndpointID is valid.
- Validate the Croatian HRFISK20Data extension against its official XSD in addition to UBL 2.1;
  use the aligned ph-ubl-hr dependency only in the eRačun module.
- Parse and validate the same single UBL payload. Reject arbitrary XML wrappers and ambiguous SBD envelopes.
- Incomplete PHIVE validation is no longer treated as successful.
- Apply the configured HTTP timeout to the complete SOAP response, including its body.
- The examples distinguish unverified responses from rejections, handle missing error details and report
  payment only after confirmed invoice acceptance.
- Run the validation example in a separate JVM with `exec:exec` so Maven can exit without waiting for a worker thread.

### Security
- Check the production response signer against the Ministry of Finance OIB and the TEST signer against APIS IT in both clients.
- Omit OIB fields and free-form service messages from diagnostic output. UBL errors identify the affected OIB field without its value.
- Mask standalone 11-digit numbers in request validation and service exception messages. Raw details remain available.
- Document that response signature checks do not check certificate revocation, including during archive verification.
- XML parsers explicitly disable external resources and limit nesting to 256 elements.

## [0.2.0] - 2026-12-07

### Added
- `fiskalizacija-eracun` is published to Maven Central.

### Changed
- Creating a UBL eRačun, the buyer's ApplicationResponse and exchanging eRačuni with the buyer are out of scope.
- `KategorijaPdv.E` is the category for an issuer outside the VAT system (e.g. a flat-rate sole trader), as in the
  official example; `O` is only for supplies outside the scope of VAT.

## [0.1.0] - 2026-11-24

### Added
- Fiscalization messages: `EvidentirajERacun`, `EvidentirajNaplatu`, `EvidentirajOdbijanje`,
  `EvidentirajIsporukuZaKojuNijeIzdanERacun`.
- Reading UBL 2.1 eRačun (HR CIUS), XAdES-B request signing, response signature check up to the FINA CA,
  XSD validation before sending.
- JPMS module `io.github.mmatokovic.fiskalizacija` with the shared classes in `io.github.mmatokovic.fiskalizacija`, Fiskalizacija 2.0
  in `io.github.mmatokovic.fiskalizacija.b2b` (`B2bClient`) and 1.0 in `io.github.mmatokovic.fiskalizacija.b2c` (`B2cClient`); the
  `io.github.mmatokovic.fiskalizacija.internal` packages are not exported.
- `Oib.ispravan` checks an OIB's check digit (ISO 7064, MOD 11,10). `UblParser` reports an invalid OIB of the seller,
  buyer or operator as an error.
- Integration tests against the Porezna uprava test environment (`B2bTestnoOkruzenjeIT`), skipped unless a demo
  certificate and OIB are provided.
- JaCoCo test coverage report.
- `B2bClient.provjeriOdgovor` checks the signature of an archived response, with the certificate chain
  validated as of the time the response was received (`Rezultat.primljeno()`).
- `pripremi*` methods return a signed, validated `PripremljeniZahtjev` without sending it; `posalji` sends it and
  `obradiOdgovor` processes a response received through your own HTTP client.
- `fiskalizacija-eracun` module (not published yet): `ERacunValidator` checks an eRačun against the UBL XSD, EN 16931
  and the HR CIUS rules. `Iznosi.izracunaj` computes line, VAT breakdown and document totals from `StavkaRacuna`
  lines by the EN 16931 rules (VAT per category and rate on the summed base, rounded half up to the cent).
- `Builder.proxy` for a forward proxy and `Builder.potpisnikOdgovora` to choose which certificate may sign responses.
- Fiskalizacija 1.0 (B2C) in the `io.github.mmatokovic.fiskalizacija.b2c` package, following technical specification v2.7:
  `B2cClient` fiscalizes invoices (`racun`, returns the JIR), changes payment data (`promijeniPodatkeRacuna`,
  `promijeniNacPlac`), reports tips (`napojnica`), manages business premises working hours (`prijaviRadnoVrijeme`,
  `obrisiRadnoVrijeme`, `dohvatiRadnoVrijeme`, `prijaviRadnoVrijemeZaPoslovnice`) and supports `provjera` and `echo`.
  Requests are signed with RSA-SHA256 and validated against the f73 schema; responses must be signed by
  `fiskalcis`/`fiskalcistest`. `Zki` computes the ZKI and `QrKod` the link for the QR code on the invoice.
- `fiskalizacija-spring-boot-starter`: Spring Boot 4 auto-configuration of `Potpisivac`, `B2bClient` and `B2cClient`
  from `fiskalizacija.*` properties, with `B2bClientCustomizer` and `B2cClientCustomizer`.
- `B2bClient` and `B2cClient` are `AutoCloseable`; on JDK 21+ `close()` closes the HTTP client.
- `B2bClient.ovlastenjaFiskalizacije` sends `OvlastenjaFiskalizacijeZahtjev` and returns the authorised OIBs
  (`OvlastenjaFiskalizacije`), available only with a valid response signature.
- `Builder.adresa` rejects a URI that is not `http` or `https` with a host, instead of failing on every send.
- The default response signer check accepts the OIB only in the subject's organizationIdentifier or serialNumber,
  where FINA puts it, and no longer anywhere in the subject text.
- XAdES signing is no longer public API (`Potpisivac.potpisi` removed); its signing time follows the client's `sat`.
- `Zki.izracunaj` throws `NeispravanZahtjevException` for an amount with more than two decimals, as the clients do.
- Fiskalizacija 2.0 follows its technical specification: test address `cistest.apis-it.hr:8509/FiskalizacijaServiceEprod`,
  `Content-Type: text/xml`, XAdES with `IssuerSerialV2` and `DataObjectFormat` as in its examples, and no item
  classification on credit notes (381) and prepayment invoices (386). `Okruzenje` gives both addresses
  (`adresaB2b()`, `adresaB2c()`) and the response signer.
- `datumVrijemeSlanja` is always written in Europe/Zagreb time. A SOAP Fault's `faultstring` is part of the
  `FiskalizacijaException` message. `Rezultat.toString()` leaves out the raw SOAP messages.
- Only KPD (`CG`) item classifications are read from UBL, VAT total BT-110 is taken from the tax total in the document
  currency, and a missing exemption reason in the HR extension falls back to the standard VAT breakdown.

### Security
- The response signature must be a child of the response element and must cover that element, and the response must
  contain exactly one response element. This prevents XML signature wrapping, where an unsigned forged response
  is read next to a validly signed one.
- Signature verification only accepts same-document references, a fixed set of algorithms and transforms, RSA
  keys of at least 2048 bits and EC keys of at least 256 bits.
- A response without `idZahtjeva` is rejected with `FiskalizacijaException`. Porezna generates `idZahtjeva`, so it is
  not compared with the request's `id`.
- By default only APIS IT's application certificate `fiskalcis` (test: `fiskalcistest`) may sign responses, as the
  specifications say; a valid FINA chain alone is not enough, since every taxpayer has a FINA certificate.
- Responses larger than 10 MB are rejected, and at most four transforms per reference are accepted.
- `Rezultat.prihvacen()` is `true` only when the response signature is `ISPRAVAN`; `prihvacenBezProvjerePotpisa()`
  tells what the response says regardless of the signature.
- A referenced id must be unique in the whole document, so a copy of the signed element hidden inside the signature
  (for example in `ds:Object`) can no longer validate a forged response. At most five references are accepted.
- A malformed `redniBrojZapisa` in a response is reported as `FiskalizacijaException`.

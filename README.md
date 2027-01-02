# fiskalizacija-java

[![build](https://github.com/mmatokovic/fiskalizacija-java/actions/workflows/build.yml/badge.svg)](https://github.com/mmatokovic/fiskalizacija-java/actions/workflows/build.yml)
[![Maven Central](https://img.shields.io/maven-central/v/io.github.mmatokovic.fiskalizacija/fiskalizacija-core)](https://central.sonatype.com/artifact/io.github.mmatokovic.fiskalizacija/fiskalizacija-core)
[![License: Apache 2.0](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)

[Dokumentacija na hrvatskom jeziku](docs/guide-hr.md) · [Integration guide](docs/guide.md) · [Changelog](CHANGELOG.md)

Java SDK for Croatian fiscalization. Read UBL invoices, validate eRačuni and send signed requests
to Porezna uprava. The core client has zero external runtime dependencies.
Maven Enforcer checks this on every build. The validator and Spring Boot starter are optional.

- **Fiskalizacija 2.0** covers issued and received eRačuni, payments, rejections, supplies without an eRačun and authorisations.
- **Fiskalizacija 1.0** covers consumer invoices, ZKI, JIR, QR links, payment changes, tips and business hours.

Use existing invoices or [generate domestic EUR invoices and credit notes](docs/guide.md#generating-ubl)
on `main`, including reverse charge and advance payments.
Your ERP or intermediary handles exchange.
Fiscalization records invoice and payment data with Porezna; it does not deliver an invoice to its recipient.
The AS4 access point, AMS/MPS discovery and full SBDH validation are separate from this SDK.
This independent project has no affiliation with Porezna uprava, Fina or APIS IT.

> **Production notice for 0.2.0.** The default signer check can reject responses signed by the
> current production `fiskalcis` certificate. The correction is on `main`. Reconcile the original
> request before retrying. Keep signature and signer checks enabled.

## Compatibility

| SDK | Java | PHIVE rules | HR CIUS |
|---|---|---|---|
| [`0.2.0`](https://github.com/mmatokovic/fiskalizacija-java/releases/tag/v0.2.0) | 17+ | 4.7.4 | 1.0.4 |
| `main` | 21+ | 5.1.4 | 1.0.4 |

PHIVE and HR CIUS versions apply to `fiskalizacija-eracun`. Java 21 is the new minimum on `main`
and for the next release (0.3.0); Java 17 users should stay on 0.2.0.
See the [0.3.0 migration guide](docs/guide.md#migrating-from-020-to-030) for changes to record patterns.
Before 1.0.0, minor releases may change the public API.
See the [1.x compatibility policy](CONTRIBUTING.md#compatibility-policy-for-1x). The installation snippets below use the latest published release.

> **Validation limits.** On `main`, invoices and credit notes issued from 1 January 2027 receive XSD and EN
> checks only. The outcome is `NEPOTPUN` unless a check fails. Earlier dates use HR CIUS 1.0.4.
> Passing `HR-BR-25` alone does not confirm that a KPD
> code is valid on the invoice date. For invoices from 1 January 2027, review your mappings and apply the
> [updated official rules](https://porezna.gov.hr/fiskalizacija/bezgotovinski-racuni/eracun).

On `main`, [generate a rejection response](docs/guide.md#rejection-response) for the seller with `UblOdgovor`.

Release 0.3.0 will wait for PHIVE to publish HR CIUS 1.0.5 support and for the SDK to pass
[issue-date regression tests](CONTRIBUTING.md#release-readiness).

## Installation

The dependencies below install [0.2.0](https://github.com/mmatokovic/fiskalizacija-java/blob/v0.2.0/README.md).
The guides track `main`. HR extension XSD validation, strict currency checks, complete group confirmation
and signed acceptance before using a JIR in QR links are changes since 0.2.0.
On 0.2.0, check the signature and the JIR yourself before printing a QR link.

Choose the module you need. Both the validator and the Spring Boot starter bring in the core client.

| Module | Use it for | API |
|---|---|---|
| `fiskalizacija-core` | UBL parsing, signing and SOAP clients | [Javadoc (JAR)](https://repo.maven.apache.org/maven2/io/github/mmatokovic/fiskalizacija/fiskalizacija-core/0.2.0/fiskalizacija-core-0.2.0-javadoc.jar) |
| `fiskalizacija-eracun` | UBL XSD, EN 16931, HR CIUS and invoice totals | [Javadoc (JAR)](https://repo.maven.apache.org/maven2/io/github/mmatokovic/fiskalizacija/fiskalizacija-eracun/0.2.0/fiskalizacija-eracun-0.2.0-javadoc.jar) |
| `fiskalizacija-spring-boot-starter` | Spring Boot 4 auto-configuration | [Javadoc (JAR)](https://repo.maven.apache.org/maven2/io/github/mmatokovic/fiskalizacija/fiskalizacija-spring-boot-starter/0.2.0/fiskalizacija-spring-boot-starter-0.2.0-javadoc.jar) |

```xml
<dependency>
    <groupId>io.github.mmatokovic.fiskalizacija</groupId>
    <artifactId>fiskalizacija-core</artifactId>
    <version>0.2.0</version>
</dependency>
```

For JPMS, add `requires io.github.mmatokovic.fiskalizacija;`.

On `main`, [select a PKCS#12 alias](docs/guide.md#spring-boot) and use
[`provjeriRacun`](docs/guide.md#b2c) for typed TEST results. See the
[operation matrix](docs/guide.md#operation-matrix) and [troubleshooting guide](docs/guide.md#troubleshooting).

## Quick start

Read a UBL 2.1 Invoice or CreditNote locally with `fiskalizacija-core`. Pass the path to the
[sample invoice](fiskalizacija-examples/src/main/resources/primjer-eracun.xml) as the first argument. It prints `1-P1-1` without a certificate or network call.

```java
import io.github.mmatokovic.fiskalizacija.b2b.UblParser;
import java.nio.file.Files;
import java.nio.file.Path;

class ReadInvoice {
    public static void main(String[] args) throws Exception {
        var racun = UblParser.racun(Files.readAllBytes(Path.of(args[0])));
        System.out.println(racun.brojDokumenta());
    }
}
```

### Validate an eRačun

For structural and business rule validation, add the validator module. On `main`, the XSD layer includes the Croatian HRFISK20Data extension from the official UBL 2.1 eRačun schema.

```xml
<dependency>
    <groupId>io.github.mmatokovic.fiskalizacija</groupId>
    <artifactId>fiskalizacija-eracun</artifactId>
    <version>0.2.0</version>
</dependency>
```

To run the [validation example](fiskalizacija-examples/src/main/java/io/github/mmatokovic/fiskalizacija/primjeri/ValidacijaERacuna.java) from a checkout, use JDK 21+.
The sample prints the selected HR CIUS rule version, findings by validation layer and the overall outcome.
On `main`, the result distinguishes an invalid invoice from incomplete validation:
`ispravan()` is true only for successful validation without errors. See [validation results](docs/guide.md#validation-results).
Local validation does not establish that the invoice has been delivered or accepted by CIS.

```bash
./mvnw install -DskipTests
./mvnw -pl fiskalizacija-examples exec:exec
```

### Send a signed request

Start with the [B2B example](docs/guide.md#b2b) or [B2C example](docs/guide.md#b2c).
The SDK checks the response signature. If the response reports acceptance but the signature cannot be
verified, check the status before resending.

The offline tests cover official examples and signing with [Fina’s public DEMO certificate](https://info.fina.hr/poslovni-digitalni-certifikati/poslovni-certifikati-za-fiskalizaciju/izdavanje-demo-aplikacijskog-certifikata-za-fiskalizaciju-s-duljinom-kljuca-rsa-3k).
The [TEST checks](docs/guide.md#testing) cover connectivity and signed responses, including certificate
errors. Fina revoked the [FISKAL 102 sample used in those checks](docs/guide.md#finas-public-demo-sample)
on 31 December 2026. Keep it offline. Use a valid, authorised test certificate for live work.
Full testing with a business certificate is optional for 1.0.0.

## Spring Boot

```xml
<dependency>
    <groupId>io.github.mmatokovic.fiskalizacija</groupId>
    <artifactId>fiskalizacija-spring-boot-starter</artifactId>
    <version>0.2.0</version>
</dependency>
```

```yaml
fiskalizacija:
  okruzenje: TEST
  certifikat: /etc/fina/app.p12
  lozinka: ${FISK_P12_LOZINKA}
```

Set `FISK_P12_LOZINKA` outside source control. Setting `okruzenje` enables `B2bClient` and `B2cClient` beans.
See [custom clients and certificates](docs/guide.md#spring-boot).

## Project

- [Integration guide](docs/guide.md) · [Runnable examples](fiskalizacija-examples/src/main/java/io/github/mmatokovic/fiskalizacija/primjeri) · [Open questions](docs/guide.md#open-questions)
- [Build and contribute](CONTRIBUTING.md) · [Report a vulnerability](SECURITY.md) · [Apache License 2.0](LICENSE)

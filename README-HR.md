# fiskalizacija-java

[![build](https://github.com/mmatokovic/fiskalizacija-java/actions/workflows/build.yml/badge.svg)](https://github.com/mmatokovic/fiskalizacija-java/actions/workflows/build.yml)
[![Maven Central](https://img.shields.io/maven-central/v/io.github.mmatokovic.fiskalizacija/fiskalizacija-core)](https://central.sonatype.com/artifact/io.github.mmatokovic.fiskalizacija/fiskalizacija-core)
[![License: Apache 2.0](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)

[English](README.md) · [Vodič za integraciju](docs/guide-hr.md) · [Povijest izmjena](CHANGELOG.md)

Java SDK za fiskalizaciju u Hrvatskoj. Čitajte UBL račune, provjeravajte eRačune i šaljite potpisane
zahtjeve Poreznoj upravi. Osnovni modul koristi samo JDK.

- **Fiskalizacija 2.0** obuhvaća izlazne i ulazne eRačune, naplate, odbijanja, isporuke bez eRačuna i ovlaštenja.
- **Fiskalizacija 1.0** obuhvaća račune u krajnjoj potrošnji, ZKI, JIR, poveznice za QR kod, promjene plaćanja, napojnice i radno vrijeme.

SDK obrađuje postojeće račune. Za izradu i razmjenu računa koristite ERP ili informacijskog posrednika.
Projekt je neovisan o Poreznoj upravi, Fini i APIS IT-u.

## Kompatibilnost

| SDK | Java | PHIVE pravila | HR CIUS |
|---|---|---|---|
| [`0.2.0`](https://github.com/mmatokovic/fiskalizacija-java/releases/tag/v0.2.0) | 17+ | 4.7.4 | 1.0.4 |
| `main` | 21+ | 5.1.4 | 1.0.4 |

Verzije pravila PHIVE i HR CIUS odnose se na `fiskalizacija-eracun`. Do verzije 1.0.0 javni API može se mijenjati između manjih izdanja.

> **Ograničenja validacije.** Validator koristi HR CIUS 1.0.4. Prolaz pravila `HR-BR-25` sam po sebi ne potvrđuje
> valjanost KPD oznake na datum izdavanja računa. Za račune od 1. siječnja 2027. provjerite oznake artikala
> i primijenite [ažurirana službena pravila](https://porezna.gov.hr/fiskalizacija/bezgotovinski-racuni/eracun).

## Instalacija

Odaberite modul prema potrebama. Validator i Spring Boot starter već uključuju osnovni modul.

| Modul | Namjena | API |
|---|---|---|
| `fiskalizacija-core` | Čitanje UBL-a, potpisivanje i SOAP klijenti | [Javadoc (JAR)](https://repo.maven.apache.org/maven2/io/github/mmatokovic/fiskalizacija/fiskalizacija-core/0.2.0/fiskalizacija-core-0.2.0-javadoc.jar) |
| `fiskalizacija-eracun` | UBL XSD, EN 16931, HR CIUS i izračun iznosa | [Javadoc (JAR)](https://repo.maven.apache.org/maven2/io/github/mmatokovic/fiskalizacija/fiskalizacija-eracun/0.2.0/fiskalizacija-eracun-0.2.0-javadoc.jar) |
| `fiskalizacija-spring-boot-starter` | Automatska konfiguracija za Spring Boot 4 | [Javadoc (JAR)](https://repo.maven.apache.org/maven2/io/github/mmatokovic/fiskalizacija/fiskalizacija-spring-boot-starter/0.2.0/fiskalizacija-spring-boot-starter-0.2.0-javadoc.jar) |

```xml
<dependency>
    <groupId>io.github.mmatokovic.fiskalizacija</groupId>
    <artifactId>fiskalizacija-core</artifactId>
    <version>0.2.0</version>
</dependency>
```

Za JPMS dodajte `requires io.github.mmatokovic.fiskalizacija;`.

## Prvi koraci

Modul `fiskalizacija-core` čita UBL 2.1 Invoice i CreditNote. Kao prvi argument proslijedite putanju do
[oglednog računa](fiskalizacija-examples/src/main/resources/primjer-eracun.xml). Program ispisuje `1-P1-1` bez certifikata i mrežnog poziva.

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

### Validacija eRačuna

Za provjeru poslovnih pravila dodajte modul za validaciju.

```xml
<dependency>
    <groupId>io.github.mmatokovic.fiskalizacija</groupId>
    <artifactId>fiskalizacija-eracun</artifactId>
    <version>0.2.0</version>
</dependency>
```

Za pokretanje [primjera validacije](fiskalizacija-examples/src/main/java/io/github/mmatokovic/fiskalizacija/primjeri/ValidacijaERacuna.java) iz repozitorija koristite JDK 21+.
Nakon upozorenja program ispisuje `eRačun je ispravan`. Validator razlikuje upozorenja od grešaka.

```bash
./mvnw install -DskipTests
./mvnw -pl fiskalizacija-examples exec:exec
```

### Slanje potpisanog zahtjeva

Pogledajte [primjer za B2B](docs/guide-hr.md#b2b) ili [primjer za B2C](docs/guide-hr.md#b2c).
SDK provjerava potpis odgovora. Ako odgovor navodi da je zahtjev prihvaćen, a potpis se ne može potvrditi,
provjerite status prije ponovnog slanja.

Lokalni testovi obuhvaćaju službene primjere i potpisivanje [Fininim javnim DEMO certifikatom](https://info.fina.hr/poslovni-digitalni-certifikati/poslovni-certifikati-za-fiskalizaciju/izdavanje-demo-aplikacijskog-certifikata-za-fiskalizaciju-s-duljinom-kljuca-rsa-3k).
Cijeli postupak još treba potvrditi na testnim servisima Porezne uprave. Pogledajte [upute za testiranje](docs/guide-hr.md#testiranje).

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

Postavite `FISK_P12_LOZINKA` izvan repozitorija. Postavka `okruzenje` omogućuje registraciju beanova
`B2bClient` i `B2cClient`. Pogledajte [prilagodbu klijenata i certifikata](docs/guide-hr.md#spring-boot).

## Projekt

- [Vodič za integraciju](docs/guide-hr.md) · [Primjeri](fiskalizacija-examples/src/main/java/io/github/mmatokovic/fiskalizacija/primjeri) · [Otvorena pitanja](docs/guide-hr.md#otvorena-pitanja)
- [Upute za doprinos](CONTRIBUTING.md) · [Prijava ranjivosti](SECURITY.md) · [Licencija Apache 2.0](LICENSE)

# fiskalizacija-java

[![build](https://github.com/mmatokovic/fiskalizacija-java/actions/workflows/build.yml/badge.svg)](https://github.com/mmatokovic/fiskalizacija-java/actions/workflows/build.yml)
[![Maven Central](https://img.shields.io/maven-central/v/io.github.mmatokovic.fiskalizacija/fiskalizacija-core)](https://central.sonatype.com/artifact/io.github.mmatokovic.fiskalizacija/fiskalizacija-core)
[![License: Apache 2.0](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
![Java 21+](https://img.shields.io/badge/Java-21%2B-orange)

[README in English](README.md)

Java klijent za fiskalizaciju prema Poreznoj upravi: **Fiskalizacija 2.0 (B2B)**, odnosno evidentiranje eRačuna i
eIzvještavanje, i **Fiskalizacija 1.0 (B2C)**, odnosno fiskalizacija računa u krajnjoj potrošnji.

- Sve četiri poruke: `EvidentirajERacun` (izlazni i ulazni), `EvidentirajNaplatu`, `EvidentirajOdbijanje`, `EvidentirajIsporukuZaKojuNijeIzdanERacun`, uz `OvlastenjaFiskalizacije` (dohvat ovlaštenja)
- Čitanje UBL 2.1 eRačuna (HR CIUS, Invoice i CreditNote, i unutar StandardBusinessDocument omotnice)
- Fiskalizacija 1.0 (B2C): računi sa ZKI-jem i JIR-om, poveznica za QR kod, promjena podataka o plaćanju, napojnice i radno vrijeme poslovnog prostora (tehnička specifikacija v2.7)
- XAdES-B potpis zahtjeva i provjera potpisa odgovora, uključujući lanac do FINA CA
- Validacija prema službenim XSD shemama prije slanja, OIB s kontrolnom znamenkom pri čitanju UBL-a
- **Bez vanjskih ovisnosti** u `fiskalizacija-core`: samo JDK 21+ (`java.xml`, `java.xml.crypto`, `java.net.http`)

> **Kompatibilnost s Javom:** sljedeće izdanje i trenutačni izvorni kod zahtijevaju Javu 21+. Dosad objavljeni
> artefakti (uključujući `fiskalizacija-eracun` 0.2.0) i dalje podržavaju Javu 17+.
>
> Status: neobjavljena verzija. Testirano na službenim primjerima Porezne uprave, **još nije testirano protiv
> testnog okruženja Porezne uprave** (vidi [Otvorena pitanja](#otvorena-pitanja)). Testovi za testno okruženje
> postoje, vidi [Testno okruženje](#testno-okruženje).

Neslužbena biblioteka, nije povezana s Poreznom upravom, FINA-om ni APIS IT-om niti je oni odobravaju.

## Instalacija

S Maven Centrala:

```xml
<dependency>
    <groupId>io.github.mmatokovic.fiskalizacija</groupId>
    <artifactId>fiskalizacija-core</artifactId>
    <version>0.1.0</version>
</dependency>
```

Za JPMS projekte: `requires io.github.mmatokovic.fiskalizacija;`

Validacija eRačuna i izračun iznosa (`ERacunValidator`, `Iznosi`) su u zasebnom modulu, od verzije 0.2.0:

```xml
<dependency>
    <groupId>io.github.mmatokovic.fiskalizacija</groupId>
    <artifactId>fiskalizacija-eracun</artifactId>
    <version>0.2.0</version>
</dependency>
```

> **Izmjene HR CIUS-a i KPD-a (1. siječnja 2027.).** `ERacunValidator` trenutačno koristi HR CIUS 1.0.4 za Invoice
> i CreditNote te ne primjenjuje validator za siječanj 2027. Prolaz pravila `HR-BR-25` sam po sebi ne potvrđuje
> da je KPD šifra važeća na datum računa. Za račune izdane od 1. siječnja 2027. provjerite mapiranje artikala na
> KPD šifre i nakon EN 16931 validacije primijenite [službeni Schematron za siječanj 2027.](https://porezna.gov.hr/fiskalizacija/bezgotovinski-racuni/eracun)
> [PHIVE pravila 5.x](https://github.com/phax/phive-rules#news-and-noteworthy) zahtijevaju Javu 21; SDK koristi
> objavljenu verziju PHIVE 5.1.4, koja još ne uključuje pravila 1.0.5.

## Primjer

```java
var potpisivac = Potpisivac.izP12(Path.of("aplikacijski-certifikat.p12"), lozinka);
var client = B2bClient.builder(Okruzenje.TEST, potpisivac).build();

Racun racun = UblParser.racun(Files.readAllBytes(Path.of("eracun.xml")));
Rezultat r = client.evidentirajERacun(VrstaERacuna.IZLAZNI, racun);

if (r.prihvacen()) {
    arhiva.spremi(r.idZahtjeva(), r.soapZahtjev(), r.soapOdgovor(), r.primljeno());
} else if (r.prihvacenBezProvjerePotpisa()) {
    log.error("Prihvaćeno, ali potpis odgovora je {}; ne šaljite ponovno", r.potpisOdgovora());
} else {
    log.warn("Porezna je odbila zahtjev: {} {}", r.greska().sifra(), r.greska().opis());
}
```

Naplata i odbijanje ne trebaju UBL, dovoljni su identifikatori računa:

```java
client.evidentirajNaplatu(new Naplata("1-P1-1", LocalDate.of(2026, 3, 1), "12345678903", "11111111119",
        LocalDate.of(2026, 3, 15), new BigDecimal("125.00"), NacinPlacanja.T));
```

## Ishodi poziva

| Situacija | Što se dogodi |
|---|---|
| Porezna prihvati zahtjev i potpis odgovora je ispravan | `Rezultat` s `prihvacen() == true` |
| Porezna prihvati zahtjev, ali potpis odgovora nedostaje ili nije pouzdan | `prihvacen() == false`, `prihvacenBezProvjerePotpisa() == true`: ne šaljite ponovno, provjerite `potpisOdgovora()` |
| Porezna odbije zahtjev (poslovna greška, npr. `S009`) | `Rezultat` s `prihvacen() == false` i `greska()` |
| Zahtjev ne prolazi XSD shemu ili iznos ima više od dvije decimale | `NeispravanZahtjevException`, ništa se ne šalje |
| UBL nema obvezna polja | `UblException` sa **svim** pronađenim greškama |
| Mreža, timeout, SOAP Fault, odgovor koji nije XML | `FiskalizacijaException` s HTTP statusom i sirovim odgovorom |
| Odgovor bez `idZahtjeva` ili s više elemenata odgovora | `FiskalizacijaException` (mogući napad ili greška posrednika) |
| Potpisivanje ne uspije, npr. ključ koji nije RSA ni EC | `IllegalStateException` |
| `null` argument | `NullPointerException` |

`Rezultat` uvijek sadrži sirovi potpisani zahtjev i odgovor (`soapZahtjev`, `soapOdgovor`), za arhivu i za
analizu odbijenih poruka. Provjera potpisa odgovora vraća se kao `PotpisOdgovora`
(`ISPRAVAN`, `NEISPRAVAN`, `NEPOUZDAN_CERTIFIKAT`, `NEDOSTAJE`). `prihvacen()` je `true` samo uz `ISPRAVAN`.

Iza korporativnog forward proxyja postavite ga s `Builder.proxy(ProxySelector.of(...))`.

Library ne drži stanje ni bazu. Za pouzdano slanje koristite outbox obrazac: spremite račun i poruku u istoj
transakciji, pošaljite, spremite odgovor, a neuspjela slanja ponavljajte u zakonskim rokovima.

## Slanje vlastitim HTTP klijentom

Metode `pripremi*` potpisuju i validiraju zahtjev bez slanja, npr. za slanje vlastitim HTTP klijentom, proxyjem
ili kroz red poruka. Odgovor se vraća metodi `obradiOdgovor`, koja radi iste provjere kao običan poziv.

```java
PripremljeniZahtjev zahtjev = client.pripremiNaplatu(List.of(naplata));
HttpResponse<String> http = mojHttpKlijent.post(zahtjev.soap());
Rezultat r = client.obradiOdgovor(zahtjev, http.statusCode(), http.body());
```

`zahtjev.soap()` šaljite bez izmjena, inače potpis više ne vrijedi, kao HTTP `POST` s headerima
`Content-Type: text/xml; charset=utf-8` i `SOAPAction: ""`.

## Provjera spremljenog odgovora

Potpis odgovora može se ponovno provjeriti i kasnije, npr. kod poreznog nadzora, iz spremljenih `soapOdgovor` i
`primljeno` iz `Rezultat`. Lanac certifikata provjerava se na trenutak primitka odgovora, jer je certifikat Porezne
u međuvremenu možda istekao.

```java
PotpisOdgovora potpis = client.provjeriOdgovor(r.soapOdgovor(), r.primljeno());
```

## Ovlaštenja fiskalizacije

`OvlastenjaFiskalizacije` (specifikacija 2.0, poglavlje 6) vraća ovlaštene OIB-ove za OIB, ili bez njega. Popis je
dostupan samo uz ispravan potpis odgovora; `ovlasteniOibiBezProvjerePotpisa()` ga daje bez obzira na potpis.

```java
List<String> ovlasteni = client.ovlastenjaFiskalizacije("12345678903").ovlasteniOibi();
```

## Ulazni eRačuni

Za račune koje ne kontrolirate postoji tolerantno čitanje: greške se skupljaju, a polja koja se nisu mogla
pročitati ostaju `null`.

```java
var greske = new ArrayList<String>();
Racun racun = UblParser.racun(xml, greske);
```

## Fiskalizacija 1.0 (B2C)

Računi u krajnjoj potrošnji, i B2B računi plaćeni gotovinom ili karticom, fiskaliziraju se s `B2cClient` iz paketa
`io.github.mmatokovic.fiskalizacija.b2c`, prema tehničkoj specifikaciji v2.7 i shemi f73.

```java
var client = B2cClient.builder(Okruzenje.TEST, potpisivac).build();

var racun = Racun.builder("12345678903", LocalDateTime.now(ZoneId.of("Europe/Zagreb")),
                new BrojRacuna("1", "POSL1", "1"), new BigDecimal("12.50"), NacinPlacanja.K, "12345678903")
        .pdv(List.of(new Porez(new BigDecimal("25.00"), new BigDecimal("10.00"), new BigDecimal("2.50"))))
        .build();

Rezultat r = client.racun(racun);
String qr = QrKod.poveznica(r, racun);   // s JIR-om, ili sa ZKI-jem ako JIR-a nema
```

- Klijent izračuna ZKI (`Zki.izracunaj`) ako ga račun nema; u svakom slučaju je u `r.zastKod()`.
- Bez JIR-a kupcu se izdaje račun sa ZKI-jem, a račun se naknadno šalje s `nakDost(true)`.
- Zahtjevi se potpisuju RSA-SHA256: testno okruženje RSA-SHA1 odbija od 1. 7. 2026., a produkcija od 1. 1. 2027.
- `prihvacen()` je `true` samo bez grešaka i uz ispravan potpis odgovora, kao kod Fiskalizacije 2.0.

Podržane su sve operacije iz specifikacije:

| Metoda | Što radi |
|---|---|
| `racun` | fiskalizira račun, vraća JIR |
| `promijeniPodatkeRacuna` | mijenja način plaćanja i OIB kupca isti dan; `null` OIB ga briše |
| `promijeniNacPlac` | mijenja samo način plaćanja; specifikacija je najavljuje za ukidanje |
| `napojnica` | prijavljuje napojnicu uz fiskalizirani račun, najkasnije dva dana nakon izdavanja |
| `prijaviRadnoVrijeme`, `obrisiRadnoVrijeme`, `dohvatiRadnoVrijeme` | radno vrijeme poslovnog prostora |
| `prijaviRadnoVrijemeZaPoslovnice` | radno vrijeme za do 100 poslovnih prostora, s ishodom za svaki u `poslovnice()` |
| `provjera` | provjerava račun bez evidentiranja; samo testno okruženje |
| `echo` | provjerava je li servis dostupan |

## Spring Boot

`fiskalizacija-spring-boot-starter` konfigurira `B2bClient` i `B2cClient` kao beanove u Spring Bootu 4:

```xml
<dependency>
    <groupId>io.github.mmatokovic.fiskalizacija</groupId>
    <artifactId>fiskalizacija-spring-boot-starter</artifactId>
    <version>0.1.0</version>
</dependency>
```

```yaml
fiskalizacija:
  okruzenje: TEST                 # ili PRODUKCIJA; bez njega se ništa ne konfigurira
  certifikat: /etc/fina/app.p12   # ili classpath:app.p12
  lozinka: ${FISK_P12_LOZINKA}
```

Ostale postavke su `xsd-validacija` te `adresa` i `timeout` (npr. `30s`; broj bez jedinice su sekunde) pod `b2b` i
`b2c`. Za ključ iz HSM-a ili trezora definirajte vlastiti `Potpisivac` bean umjesto `certifikat`. Bean
`B2bClientCustomizer` ili `B2cClientCustomizer` postavlja ostatak buildera, npr. proxy ili `sslContext` za gateway
čiji certifikat nije od FINA-e; vlastiti `B2bClient` ili `B2cClient` bean zamjenjuje konfigurirani.

## Testne okoline

Klijent poziva samo SOAP servise iz `Okruzenje.TEST`. Porezna uz njih nudi i dva web portala:

- [LIPO](https://porezna.gov.hr/fiskalizacija/bezgotovinski-racuni/bezgotovinski-racuni-novosti/o/u-produkciji-web-aplikacija-lipo)
  (Lista identifikatora poreznih obveznika) ima testnu okolinu `https://fiskalizacija-test.porezna-uprava.hr`, u kojoj
  OIB `02994650199` prikazuje testni skup podataka.
- [Portal za testiranje sukladnosti](https://porezna.gov.hr/fiskalizacija/bezgotovinski-racuni/bezgotovinski-racuni-novosti/o/pokrenut-portal-za-testiranje)
  (`https://pts.porezna-uprava.hr/`) namijenjen je pristupnim točkama i nudi opcionalne testne scenarije za razmjenu
  eRačuna, fiskalizaciju i MPS. Pristup se dodjeljuje kroz ePoreznu.

## Otvorena pitanja

Ovi izbori prate tehničke specifikacije, ali ih još treba potvrditi na testnom okruženju:

1. Adresa Fiskalizacije 2.0: `https://cistest.apis-it.hr:8509/FiskalizacijaServiceEprod` (test) i
   `https://cis.porezna-uprava.hr:8509/FiskalizacijaService` (produkcija), ista za eFiskalizaciju i eIzvještavanje
   (specifikacija 2.0, poglavlje 10).
2. Odgovore u oba sustava potpisuje aplikacijski certifikat APIS IT-a `fiskalcis` (u testu `fiskalcistest`), a ne
   TLS certifikat (2.0 poglavlje 9, 1.0 poglavlje 5). Testni certifikat nosi OIB `02994650199`; pretpostavka je da ga
   nosi i produkcijski. Ako ne, postavite vlastitu provjeru s `Builder.potpisnikOdgovora(...)`.
3. `idZahtjeva` u odgovoru 2.0 generira Porezna (poglavlje 5.7.1.1), pa se ne uspoređuje s `id`-em zahtjeva;
   `Rezultat` čuva oba.
4. Zahtjevi su SOAP 1.1 s `Content-Type: text/xml; charset=utf-8`; specifikacija 2.0 traži SOAP 1.1 i WS-I, ali
   zaglavlje ne navodi.
5. XAdES potpis prati primjere iz specifikacije (SHA-512 sažetak certifikata, `IssuerSerialV2`, `DataObjectFormat`);
   sam tekst traži samo XAdES-B.
6. Objavljeni primjeri odgovora 2.0 potpisani su RSA-SHA1, a JDK-ov `secureValidation` SHA-1 odbija i ne može se
   dopustiti samo za jedan kontekst. Zato je isključen, a njegova bitna pravila provjeravaju se eksplicitno: samo
   reference unutar dokumenta, popis dopuštenih algoritama i transformacija, RSA ključ od najmanje 2048 bita i EC
   ključ od najmanje 256.
7. B2C `prijaviRadnoVrijeme` šalje se sa SOAPAction od `promijeniPodatkeRacuna`, kao u službenom WSDL-u v1.10.
8. `OvlastenjaFiskalizacije`: specifikacija ne kaže čija su ovlaštenja na popisu ni što vraća zahtjev bez `oib`.
   Njezin primjer neuspješnog odgovora ima prazan `ovlasteniOib` i nema šifru greške, što XSD ne dopušta; takav
   odgovor daje praznu listu, a SOAP Fault je `FiskalizacijaException`.

Svaki porezni obveznik ima FINA certifikat, pa ispravan lanac sam nije dovoljan. OIB se priznaje samo tamo gdje ga
FINA upisuje: u organizationIdentifier (`HR02994650199` u `fiskalcistest`) ili u serialNumber
(`VATHR-18683136487.341` u Poreznom TLS certifikatu), nikad drugdje u subjektu, koji vlasnik certifikata dijelom bira sam.

## Izvan opsega

Izrada UBL eRačuna i kupčevog ApplicationResponsea te razmjena eRačuna s kupcem. Biblioteka čita, validira i
fiskalizira eRačun koji već imate, npr. iz ERP-a ili od informacijskog posrednika.

## Moduli i API

| Artefakt | Sadržaj |
|---|---|
| `fiskalizacija-core` | poruke Fiskalizacije 2.0 i 1.0, čitanje UBL-a, potpis; samo JDK |
| `fiskalizacija-eracun` | validacija eRačuna prema UBL XSD-u, EN 16931 i HR CIUS pravilima (koristi phax phive-rules) i izračun iznosa računa po EN 16931 |
| `fiskalizacija-spring-boot-starter` | Spring Boot 4 auto-konfiguracija za `B2bClient` i `B2cClient` |
| `fiskalizacija-examples` | pokretljivi primjeri; ne objavljuje se |

`fiskalizacija-core` je JPMS modul `io.github.mmatokovic.fiskalizacija`. Javni API su tri paketa:
`io.github.mmatokovic.fiskalizacija` (zajedničko: `Potpisivac`, `Okruzenje`, `FinaCertifikati`, `Oib`, iznimke),
`io.github.mmatokovic.fiskalizacija.b2b` (Fiskalizacija 2.0: `B2bClient`, `UblParser` i podaci poruka) i
`io.github.mmatokovic.fiskalizacija.b2c` (Fiskalizacija 1.0: `B2cClient`, `Zki`, `QrKod` i podaci poruka); paket `io.github.mmatokovic.fiskalizacija.internal` modul ne izvozi i mijenja se bez najave.
Do verzije 1.0.0 javni API se može mijenjati između minor verzija (vidi [CHANGELOG.md](CHANGELOG.md)).

## Build

```bash
./mvnw verify        # Windows: mvnw.cmd verify
```

Testovi rade bez mreže i bez pravog certifikata: koriste službene primjere Porezne uprave
(`src/test/resources/primjeri`) i samopotpisani testni certifikat. Službeni primjeri eRačuna datirani su 2025.,
a shema fiskalizacijske poruke dopušta datum izdavanja tek od 01.01.2026., pa ih testovi pomiču u 2026.

Izvještaj o pokrivenosti testovima je u `fiskalizacija-core/target/site/jacoco/index.html`.

## Testno okruženje

### Javni Finin DEMO primjer

Preuzmite [RSA 3072 DEMO primjer za fiskalizaciju](https://info.fina.hr/poslovni-digitalni-certifikati/poslovni-certifikati-za-fiskalizaciju/izdavanje-demo-aplikacijskog-certifikata-za-fiskalizaciju-s-duljinom-kljuca-rsa-3k) od Fine i upotrijebite lozinku navedenu na toj stranici.
Datoteku `.p12` čuvajte izvan repozitorija. Primjer služi za lokalnu provjeru učitavanja certifikata i potpisivanja
zahtjeva. Testove u nastavku pokrenite samo s DEMO certifikatom i OIB-om ovlaštenima u testnom sustavu Porezne uprave.

`FinaDemoLokalniIT` provjerava B2B zahtjev i B2C ZKI bez poziva CIS-u:

```bash
FISK_DEMO_P12=/outside/repo/demo.p12 FISK_DEMO_PASSWORD=... ./mvnw -pl fiskalizacija-core verify -Dit.test=FinaDemoLokalniIT
```

### Testovi prema Poreznoj

`B2bTestnoOkruzenjeIT` šalje stvarne poruke na testno okruženje Porezne uprave: izlazni eRačun pa naplatu,
ulazni eRačun pa odbijanje, i isporuku bez eRačuna. Treba demo aplikacijski certifikat (FINA Demo CA) i OIB na
koji je izdan; bez njih se testovi preskaču.

`B2cTestnoOkruzenjeIT` radi isto za Fiskalizaciju 1.0 (`-Dit.test=B2cTestnoOkruzenjeIT`). Računi i radno vrijeme trebaju
još `FISK_OZN_POS_PR`, poslovni prostor otvoren na OIB certifikata u testnom okruženju.

```bash
FISK_P12=/putanja/demo.p12 FISK_P12_LOZINKA=... FISK_OIB=... ./mvnw verify -Dit.test=B2bTestnoOkruzenjeIT
```

```powershell
$env:FISK_P12='C:\putanja\demo.p12'; $env:FISK_P12_LOZINKA='...'; $env:FISK_OIB='...'; .\mvnw.cmd verify "-Dit.test=B2bTestnoOkruzenjeIT"
```

## Primjeri

`fiskalizacija-examples` sadrži pokretljive programe u paketu `io.github.mmatokovic.fiskalizacija.primjeri`:

| Klasa | Što radi |
|---|---|
| `ValidacijaERacuna` | validira eRačun prema UBL XSD-u, EN 16931 i HR CIUS-u; ne treba certifikat |
| `EvidentiranjeERacuna` | validira izlazni eRačun i fiskalizira ga na testnom okruženju |
| `EvidentiranjeNaplate` | fiskalizira izlazni eRačun pa njegovu naplatu |
| `FiskalizacijaRacuna` | fiskalizira račun Fiskalizacije 1.0 i ispisuje JIR, ZKI i poveznicu za QR kod; treba i `FISK_OZN_POS_PR` |

Svaki prima putanju do eRačuna kao neobvezan argument. Bez nje koriste `primjer-eracun.xml` s OIB-om iz
`FISK_OIB`, novim brojem računa i današnjim datumom. Primjeri fiskalizacije trebaju iste varijable kao testno
okruženje iznad.

```bash
./mvnw install -DskipTests
./mvnw -pl fiskalizacija-examples exec:java -Dexec.mainClass=io.github.mmatokovic.fiskalizacija.primjeri.ValidacijaERacuna
```

Za doprinos vidi [CONTRIBUTING.md](CONTRIBUTING.md), a za prijavu ranjivosti [SECURITY.md](SECURITY.md) (oboje na engleskom).

## Licencija

Apache License 2.0, vidi [LICENSE](LICENSE).

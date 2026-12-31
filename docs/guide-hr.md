# Vodič za integraciju

[Prvi koraci](#prvi-koraci) · [English](guide.md) · [Testiranje](#testiranje) · [Primjeri](#primjeri)

## Prvi koraci

U `pom.xml` dodajte [Maven ovisnost](../README.md#installation) za odabrani modul.
Za [čitanje UBL računa](../README.md#quick-start) dovoljan je `fiskalizacija-core`.
Za [validaciju eRačuna](#primjeri) koristite `fiskalizacija-eracun`, koji uključuje osnovni modul.
Oba primjera možete pokrenuti bez certifikata i mrežnog poziva.

> **Ograničenja validacije.** Validator koristi HR CIUS 1.0.4. Prolaz pravila `HR-BR-25` sam po sebi ne potvrđuje
> valjanost KPD oznake na datum izdavanja računa. Za račune od 1. siječnja 2027. provjerite oznake artikala
> i primijenite [ažurirana službena pravila](https://porezna.gov.hr/fiskalizacija/bezgotovinski-racuni/eracun).

Koristite jedan klijent po konfiguraciji i zatvorite ga pri gašenju aplikacije. U primjerima klijente zatvaramo nakon poziva.
Za pozive prema `Okruzenje.TEST` koristite ovlašteni testni certifikat. Lozinke i datoteke PKCS#12 čuvajte izvan repozitorija.

## B2B

Primjer [EvidentiranjeERacuna](../fiskalizacija-examples/src/main/java/io/github/mmatokovic/fiskalizacija/primjeri/EvidentiranjeERacuna.java) uključuje validaciju prije slanja.
U nastavku su ulazni podaci putanja `Path p12`, lozinka `char[] lozinka` i UBL račun `byte[] xml`.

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

Otvorenim klijentom prijavite naplatu prema identifikatorima računa. UBL datoteka nije potrebna.

```java
client.evidentirajNaplatu(new Naplata("1-P1-1", LocalDate.of(2026, 3, 1), "12345678903", "11111111119",
        LocalDate.of(2026, 3, 15), new BigDecimal("125.00"), NacinPlacanja.T));
```

## Ishodi poziva

| Situacija | Što se dogodi |
|---|---|
| Porezna prihvati zahtjev i potpis odgovora je ispravan | `Rezultat` s `prihvacen() == true` |
| Odgovor navodi da je zahtjev prihvaćen, ali potpis nedostaje ili nije pouzdan | `prihvacen() == false`, `prihvacenBezProvjerePotpisa() == true`: ne šaljite ponovno, provjerite `potpisOdgovora()` |
| Porezna odbije zahtjev (poslovna greška, npr. `S009`) | `Rezultat` s `prihvacen() == false` i neobveznom greškom `greska()` |
| Zahtjev ne prolazi XSD shemu ili iznos ima više od dvije decimale | `NeispravanZahtjevException`, ništa se ne šalje |
| UBL nema obvezna polja | `UblException` sa **svim** pronađenim greškama |
| Mreža, timeout, SOAP Fault, odgovor koji nije XML | `FiskalizacijaException` s HTTP statusom i sirovim odgovorom ako su dostupni |
| Odgovor bez `idZahtjeva` ili s više elemenata odgovora | `FiskalizacijaException` (mogući napad ili greška posrednika) |
| Potpisivanje ne uspije, npr. ključ koji nije RSA ni EC | `IllegalStateException` |
| `null` argument | `NullPointerException` |

`Rezultat` uvijek sadrži sirovi potpisani zahtjev i odgovor (`soapZahtjev`, `soapOdgovor`), za arhivu i za
analizu odbijenih poruka. Provjera potpisa odgovora vraća se kao `PotpisOdgovora`
(`ISPRAVAN`, `NEISPRAVAN`, `NEPOUZDAN_CERTIFIKAT`, `NEDOSTAJE`). `prihvacen()` je `true` samo uz `ISPRAVAN`.

Provjera potpisa odgovora obuhvaća lanac certifikata i identitet potpisnika. Opoziv certifikata ne provjerava
se putem CRL-a ni OCSP-a. Za arhivirane odgovore `provjeriOdgovor` provjerava lanac u zadanom trenutku primitka.
Ishod `ISPRAVAN` ne potvrđuje da certifikat tada nije bio opozvan.

U dnevnik zapisujte identifikatore zahtjeva i šifre grešaka. Sirovi SOAP, detalji validacije i poruke servisa mogu sadržavati OIB-e.

Iza korporativnog forward proxyja postavite ga s `Builder.proxy(ProxySelector.of(...))`.

SDK ne koristi bazu podataka. Za pouzdano slanje spremite račun i zapis u izlaznom redu u istoj transakciji.
Arhivirajte zahtjev, odgovor i vrijeme primitka. Prije ponovnog slanja provjerite neizvjestan ishod.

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

Parser zahtijeva točno jedan ukupni PDV (BT-110) u valuti računa. Valjan EndpointID ne može zamijeniti neispravan OIB u polju CompanyID.

Za račune koje ne kontrolirate postoji tolerantno čitanje: greške se skupljaju, a polja koja se nisu mogla
pročitati ostaju `null`.

```java
var greske = new ArrayList<String>();
Racun racun = UblParser.racun(xml, greske);
```

## Rezultati validacije

SDK trenutačno koristi HR CIUS 1.0.4. Za izdanje 0.3.0 čekamo da PHIVE objavi pravila 1.0.5.
Zatim ćemo testovima potvrditi da se na račune i odobrenja izdane do 31. prosinca 2026. primjenjuje
verzija 1.0.4, a od 1. siječnja 2027. verzija 1.0.5.

Na grani `main` (planirano za 0.3.0), `ERacunValidator.validiraj(xml)` vraća odabranu verziju HR CIUS
pravila, ukupni ishod i nalaze. XSD sloj provjerava UBL 2.1 i hrvatsku ekstenziju HRFISK20Data. Svaki `Nalaz` navodi sloj (`XML`, `OMOTNICA`, `XSD`, `EN_16931`,
`HR_CIUS` ili `NEPOZNAT`), razinu, pravilo, poruku i lokaciju.

```java
var rezultat = ERacunValidator.validiraj(xml);
System.out.println(rezultat.verzijaHrPravila());
System.out.println(rezultat.ishod());
rezultat.nalazi().forEach(n -> System.out.println(n.sloj() + " " + n.pravilo() + ": " + n.poruka()));
```

Samo je `ISPRAVAN` uspješna validacija. `NEISPRAVAN` znači da ulaz ne prolazi provjeru;
`NEPOTPUN` znači da validator nije mogao utvrditi valjanost. Takav račun ne šaljite kao validiran.
Verzija HR pravila je null ako parsiranje ili odabir sadržaja omotnice ne uspije prije odabira pravila.
Kod StandardBusinessDocument omotnice parser i validator traže SBDH zaglavlje i točno jedan izravni
Invoice ili CreditNote. Ne provjeravaju sadržaj zaglavlja, metapodatke dostave ni AS4 prijenos.
Lokalna validacija nije potvrda prihvata CIS-a ili dokaz dostave.

## B2C

Cijeli primjer [FiskalizacijaRacuna](../fiskalizacija-examples/src/main/java/io/github/mmatokovic/fiskalizacija/primjeri/FiskalizacijaRacuna.java) koristi paket
`io.github.mmatokovic.fiskalizacija.b2c` (v2.7, shema f73). Odgovor može sadržavati JIR i kad
`prihvacen()` vraća `false`. `QrKod.poveznica(r, racun)` koristi JIR samo za potvrđeni prihvat, inače ZKI.
Za grupnu prijavu radnog vremena provjerite `poslovnice()`. Svaka vraćena poslovnica mora imati potvrdu bez grešaka.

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

- Klijent izračuna ZKI (`Zki.izracunaj`) ako ga račun nema; u svakom slučaju je u `r.zastKod()`.
- `nakDost(true)` označava naknadnu dostavu. Prije toga provjerite ishod prethodnog poziva i eventualne greške.
- Zahtjevi se potpisuju RSA-SHA256: testno okruženje RSA-SHA1 odbija od 1. 7. 2026., a produkcija od 1. 1. 2027.
- `prihvacen()` je `true` samo bez grešaka i uz ispravan potpis odgovora, kao kod Fiskalizacije 2.0.

### Operacije B2C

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

Pogledajte [osnovnu konfiguraciju](../README.md#spring-boot). Postavka `xsd-validacija` vrijedi za oba klijenta.
Adresu (`adresa`) i vrijeme čekanja (`timeout`, zadano `30s`) postavite zasebno pod `b2b` i `b2c`.

- Za ključ iz HSM-a ili trezora definirajte bean `Potpisivac` umjesto postavke `certifikat`.
- Za proxy ili prilagođeni `sslContext` koristite `B2bClientCustomizer` ili `B2cClientCustomizer`.
- Vlastiti bean `B2bClient` ili `B2cClient` zamjenjuje odgovarajući automatski konfigurirani klijent.

## Testiranje

Na testnom okruženju 31. prosinca 2026. B2C `echo` vratio je poslani tekst. Uz javni Finin DEMO primjer
B2B `ovlastenjaFiskalizacije()` bez OIB-a i B2C `provjera` vratili su HTTP 200 s ispravnim potpisima
odgovora. B2C `provjera` vratila je šifru `v100`. Tim provjerama nismo evidentirali račune.

Za izdanje 1.0.0 nije obvezno testirati sve operacije s ovlaštenim poslovnim certifikatom. Ako pokrenete
testove prema Poreznoj u nastavku, podijelite samo anonimizirane rezultate.

Uz `Okruzenje.TEST` klijent poziva testne SOAP servise. Porezna uz njih nudi i dva web portala:

- [LIPO](https://porezna.gov.hr/fiskalizacija/bezgotovinski-racuni/bezgotovinski-racuni-novosti/o/u-produkciji-web-aplikacija-lipo)
  (Lista identifikatora poreznih obveznika) ima testnu okolinu `https://fiskalizacija-test.porezna-uprava.hr`, u kojoj
  OIB `02994650199` prikazuje testni skup podataka.
- [Portal za testiranje sukladnosti](https://porezna.gov.hr/fiskalizacija/bezgotovinski-racuni/bezgotovinski-racuni-novosti/o/pokrenut-portal-za-testiranje)
  (`https://pts.porezna-uprava.hr/`) namijenjen je pristupnim točkama i nudi opcionalne testne scenarije za razmjenu
  eRačuna, fiskalizaciju i MPS. Pristup se dodjeljuje kroz ePoreznu.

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
koji je izdan; postavljanjem `FISK_P12` uključujete testove prema servisu.

`B2cTestnoOkruzenjeIT` provjerava Fiskalizaciju 1.0 (`-Dit.test=B2cTestnoOkruzenjeIT`). Računi i radno vrijeme trebaju
još `FISK_OZN_POS_PR`, poslovni prostor otvoren na OIB certifikata u testnom okruženju.

```bash
FISK_P12=/putanja/demo.p12 FISK_P12_LOZINKA=... FISK_OIB=... ./mvnw -pl fiskalizacija-core verify -Dit.test=B2bTestnoOkruzenjeIT
```

```powershell
$env:FISK_P12='C:\putanja\demo.p12'; $env:FISK_P12_LOZINKA='...'; $env:FISK_OIB='...'; .\mvnw.cmd -pl fiskalizacija-core verify "-Dit.test=B2bTestnoOkruzenjeIT"
```

## Primjeri

`fiskalizacija-examples` sadrži pokretljive programe u paketu `io.github.mmatokovic.fiskalizacija.primjeri`:

| Klasa | Što radi |
|---|---|
| [`ValidacijaERacuna`](../fiskalizacija-examples/src/main/java/io/github/mmatokovic/fiskalizacija/primjeri/ValidacijaERacuna.java) | validira eRačun prema UBL XSD-u, EN 16931 i HR CIUS-u; ne treba certifikat |
| [`EvidentiranjeERacuna`](../fiskalizacija-examples/src/main/java/io/github/mmatokovic/fiskalizacija/primjeri/EvidentiranjeERacuna.java) | validira izlazni eRačun i fiskalizira ga na testnom okruženju |
| [`EvidentiranjeNaplate`](../fiskalizacija-examples/src/main/java/io/github/mmatokovic/fiskalizacija/primjeri/EvidentiranjeNaplate.java) | fiskalizira izlazni eRačun pa prijavljuje naplatu tek nakon potvrđenog prihvata |
| [`FiskalizacijaRacuna`](../fiskalizacija-examples/src/main/java/io/github/mmatokovic/fiskalizacija/primjeri/FiskalizacijaRacuna.java) | fiskalizira račun Fiskalizacije 1.0 i ispisuje JIR, ZKI i poveznicu za QR kod; treba i `FISK_OZN_POS_PR` |

`ValidacijaERacuna` čita datoteku ili neizmijenjeni ogledni račun. Dva primjera za B2B primaju datoteku
ili u ogledni račun unose `FISK_OIB`, novi broj i današnji datum. Primjer za B2C izrađuje vlastiti račun.
Tri primjera koja šalju podatke koriste postavke za testno okruženje navedene iznad.

Iz korijena repozitorija pokrenite validator u zasebnom JVM-u.

```bash
./mvnw install -DskipTests
./mvnw -pl fiskalizacija-examples exec:exec
```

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

## Paketi javnog API-ja

`fiskalizacija-core` je JPMS modul `io.github.mmatokovic.fiskalizacija`. Javni API su tri paketa:
`io.github.mmatokovic.fiskalizacija` (zajedničko: `Potpisivac`, `Okruzenje`, `FinaCertifikati`, `Oib`, iznimke),
`io.github.mmatokovic.fiskalizacija.b2b` (Fiskalizacija 2.0: `B2bClient`, `UblParser` i podaci poruka) i
`io.github.mmatokovic.fiskalizacija.b2c` (Fiskalizacija 1.0: `B2cClient`, `Zki`, `QrKod` i podaci poruka); paket `io.github.mmatokovic.fiskalizacija.internal` modul ne izvozi i mijenja se bez najave.
Do verzije 1.0.0 javni API se može mijenjati između minor verzija (vidi [CHANGELOG.md](../CHANGELOG.md)).

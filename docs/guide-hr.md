# Vodič za integraciju

[Prvi koraci](#prvi-koraci) · [English](guide.md) · [Testiranje](#testiranje) · [Primjeri](#primjeri)

## Prvi koraci

U `pom.xml` dodajte [Maven ovisnost](../README.md#installation) za odabrani modul.
Za [čitanje UBL računa](../README.md#quick-start) dovoljan je `fiskalizacija-core`.
Za [validaciju eRačuna](#primjeri) koristite `fiskalizacija-eracun`, koji uključuje osnovni modul.
Oba primjera možete pokrenuti bez certifikata i mrežnog poziva.

> **Ograničenja validacije.** Na grani `main` za datume izdavanja od 1. siječnja 2027. provode se samo
> XSD i EN provjere. Za ranije datume primjenjuje se HR CIUS 1.0.4. Prolaz pravila `HR-BR-25` sam po sebi ne potvrđuje
> valjanost KPD oznake na datum izdavanja računa. Za račune od 1. siječnja 2027. provjerite oznake artikala
> i primijenite [ažurirana službena pravila](https://porezna.gov.hr/fiskalizacija/bezgotovinski-racuni/eracun).

Koristite jedan klijent po konfiguraciji i zatvorite ga pri gašenju aplikacije. U primjerima klijente zatvaramo nakon poziva.
Za pozive prema `Okruzenje.TEST` koristite ovlašteni testni certifikat. Lozinke i datoteke PKCS#12 čuvajte izvan repozitorija.

## Migracija s 0.2.0 na 0.3.0

Za prevođenje i pokretanje koristite Javu 21 ili noviju. Uskladite verzije svih SDK modula.
Za izradu i validaciju UBL-a dovoljna je jedna ovisnost, `fiskalizacija-eracun`.

Stari konstruktori ostaju dostupni. Pri ponovnom prevođenju prilagodite obrasce za rastavljanje
recorda ili koristite pristupne metode poput `if (objekt instanceof RezultatValidacije r && r.ispravan())`.

| Record | Broj komponenti | Nove komponente |
|---|---|---|
| `Nalaz` | 4 → 5 | `sloj` |
| `RezultatValidacije` | 1 → 3 | `verzijaHrPravila`, `ishod` |
| `OvlastenjaFiskalizacije` | 7 → 8 | `greska` |
| `FiskalizacijaProperties` | 6 → 7 | `alias` nakon `lozinka` |

Spremite i učitajte sve tri komponente rezultata validacije. Ako imate samo nalaze, koristite
`RezultatValidacije.sazmiNalaze(nalazi)`. Kao i zastarjeli konstruktor s jednim argumentom,
vraća `NEISPRAVAN` za nalaze s greškama, inače `NEPOTPUN`.

## B2B

Vodič prati `main`. Za objavljeno izdanje pogledajte [dokumentaciju 0.2.0](https://github.com/mmatokovic/fiskalizacija-java/blob/v0.2.0/README.md).
 Provjera XSD-a zadano je uključena i pri pripremi. Isključuje se s `xsdValidacija(false)`.
 Prilagođena produkcijska adresa mora koristiti HTTPS.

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
var naplataRezultat = client.evidentirajNaplatu(new Naplata("1-P1-1", LocalDate.of(2026, 3, 1), "12345678903", "11111111119",
        LocalDate.of(2026, 3, 15), new BigDecimal("125.00"), NacinPlacanja.T));

if (naplataRezultat.potpisOdgovora() != PotpisOdgovora.ISPRAVAN) {
    System.err.println(naplataRezultat.potpisOdgovora());
} else {
    System.out.println(naplataRezultat.prihvacen());
}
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

Ovdje koristite TEST klijent. Uvezite `java.net.http.*`, `java.time.Duration`, `java.io.IOException`,
`java.nio.charset.StandardCharsets` i `java.util.List`. Obradite prekid i pogreške čitanja u pozivatelju.
Primjer ograničava broj bajtova. Na JDK-u 21 rok zahtjeva ne ograničava naknadno čitanje toka.
Za ograničenje vremena koje uključuje tijelo koristite `client.posalji(zahtjev)`.

Pripremljeni objekt vrijedi u memoriji i za isto okruženje. Nakon ponovnog pokretanja prije nove pripreme
provjerite ishod. Kod isteka vremena, neispravnog odgovora ili nepotvrđenog potpisa ishod je nepoznat.
Za podršku sačuvajte lokalni ID i ID koji vraća CIS jer se mogu razlikovati. Prazan popis ne dokazuje ovlaštenje.

Metode `pripremi*` potpisuju i po postavkama validiraju zahtjev bez slanja, npr. za slanje vlastitim HTTP klijentom, proxyjem
ili kroz red poruka. Odgovor se vraća metodi `obradiOdgovor`, koja radi iste provjere kao običan poziv.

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

Na grani `main` svaki neprazan `ovlasteniOib` mora sadržavati točno 11 znamenki. Jedan neispravan unos
uzrokuje `FiskalizacijaException` za cijeli odgovor. Provjerava se samo format. Prazan unos iz službenog
primjera neuspjeha i dalje daje prazan popis. Prazan popis ne dokazuje ovlaštenje.

Na grani `main` provjerite potpis prije uporabe `greska()`. Potpisano odbijanje poput `S003` vraća se kao
rezultat sa servisnom greškom. Poziv `ovlasteniOibi()` tada ili kod nepotvrđenog potpisa baca
`IllegalStateException`. Metodu `ovlasteniOibiBezProvjerePotpisa()` koristite samo za dijagnostiku.
Odgovor koji istodobno sadrži odbijanje i popis OIB-a uzrokuje `FiskalizacijaException`.

Na grani `main` polja `idZahtjeva` i `prihvacenZahtjev` u B2B odgovoru smiju sadržavati samo tekst.
Identifikator servisa mora biti UUID prema shemi. Neispravan UUID ili ugniježđeni element
uzrokuje `FiskalizacijaException` čak i ako je potpis odgovora ispravan.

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

## Ulazni eRačuni

Na grani `main` strogo čitanje odbija ponovljena jednoznačna polja poput broja računa, datuma izdavanja,
vrste dokumenta, izdavatelja i primatelja. Tolerantno čitanje bilježi grešku i za spornu vrijednost vraća
null. Ispravite izvor prije pripreme zahtjeva. Popisi poput stavki računa i dalje su podržani.

Svaki `cac:AllowanceCharge` na razini dokumenta mora imati točno jedan `cbc:ChargeIndicator`. On i neobvezni
`cbc:CopyIndicator` prihvaćaju samo `true`, `false`, `1` ili `0`. Tolerantno čitanje prijavljuje neispravne
indikatore, preskače popuste i troškove nepoznate vrste te za neispravnu oznaku kopije vraća `false`.

Parser zahtijeva točno jedan ukupni PDV (BT-110) u valuti računa. Za izdavatelja izvan PDV-a
čita OIB iz `CompanyID` u shemi `FRE` (BT-32), čak i kad je elektronička adresa GLN (`0088`).
Ako je adresa OIB (`9934`), mora se podudarati s navedenim poreznim OIB-om.

Za račune koje ne kontrolirate postoji tolerantno čitanje: greške se skupljaju, a polja koja se nisu mogla
pročitati ostaju `null`.

```java
var greske = new ArrayList<String>();
Racun racun = UblParser.racun(xml, greske);
```

## Izrada UBL-a

Na grani `main` modul `fiskalizacija-eracun` izrađuje nepotpisane UBL 2.1 račune (P1, 380) u eurima
za dva hrvatska obveznika PDV-a. Pripremite izdavatelja i primatelja (`ERacun.Stranka`), operatera
(`ERacun.Operater`) i IBAN izdavatelja. Koristite kategoriju S sa stopom 5, 13 ili 25 % ili kategoriju
Z sa stopom 0 %. Prije razmjene provjerite generirani XML.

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

Za stavke s nultom stopom koristite `KategorijaPdv.Z` i `UblGenerator.generiraj`. Možete ih kombinirati
sa stavkama kategorije S. Generator upisuje `HR:Z` bez razloga oslobođenja.

```java
var proizvod = new StavkaRacuna("Proizvod", BigDecimal.ONE, "H87",
        new BigDecimal("100.00"), null, KategorijaPdv.Z, BigDecimal.ZERO, "62.20.20");
```

Za oslobođenu isporuku (kategorija E) navedite isti razlog oslobođenja za sve stavke.
Generator ga upisuje na svaku stavku, u raščlambu PDV-a i u proširenje `HRFISK20Data`.
Za izdavatelja u sustavu PDV-a koristite `generirajOslobodeniRacun` kako biste zadržali
PDV identifikacijski broj izdavatelja i shemu `VAT`.

```java
var usluga = new StavkaRacuna("Usluga", BigDecimal.ONE, "H87",
        new BigDecimal("100.00"), null, KategorijaPdv.E, null, "62.20.20");
var dokument = new ERacun("1-P1-1", LocalDate.of(2026, 12, 1), LocalTime.NOON,
        LocalDate.of(2026, 12, 31), null, izdavatelj, primatelj, operater,
        new ERacun.Placanje(iban, null, null), List.of(usluga));
byte[] xml = UblGenerator.generirajOslobodeniRacun(dokument, razlogOslobodenja);
```

Za izdavatelja izvan sustava PDV-a pozovite
`UblGenerator.generirajZaIzdavateljaIzvanPdv(dokument, razlogOslobodenja)`.
Tada se koristi OIB izdavatelja sa shemom `FRE`. Obje metode očekuju primatelja u sustavu PDV-a.

Za prijenos porezne obveze koristite `KategorijaPdv.AE` i `BigDecimal.ZERO` na svim stavkama.
Navedite jedan razlog za poreznu raščlambu. [IzradaERacuna](../fiskalizacija-examples/src/main/java/io/github/mmatokovic/fiskalizacija/primjeri/IzradaERacuna.java)
prima putanju nove XML datoteke kao jedini argument. Prije uporabe zamijenite ogledni IBAN i razlog.

U Spring Boot aplikaciji uz starter dodajte `fiskalizacija-eracun` i uključite B2B klijent.
Ovaj servis lokalno potpisuje zahtjev za fiskalizaciju bez slanja.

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

Za svaki dokument izradite novi `UblGenerator.za(racun)`, odaberite opcije i pozovite `generiraj()`.

| Namjena | Opcije |
| --- | --- |
| Neoporezivo (O), obračun po naplati | `neoporezivo(razlog)`, `obracunPoNaplati()` |
| Predujam (386), storno (384) | `predujam()`, `stornoPredujma(prethodni)`. Oba dokumenta imaju iznos za plaćanje nula. Za storno koristite negativne količine. |
| Odobrenje (381), konačni račun (380) | `odobrenje(prethodni)`, `konacniRacun(prethodni, predujam)`. Predujam mora ostati pozitivan i nakon poziva `placeniIznos`. Dodatne reference navedite s `prethodniRacun(referenca)`. |
| Popusti i troškovi | `popust`, `trosak` na dokumentima S/Z ili `popustStavke`, `trosakStavke` s brojem retka od 1 |
| Posebne naknade na dokumentima S/Z | Kombinirajte `neoporezivaNaknada`, `povratnaNaknada` i `porezNaPotrosnju`. Za PPMV koristite `leasing`, a za jednu zasebnu stavku `povratnaNaknadaNaStavci`. |
| Dodatni podaci | `poslovnaJedinicaPrimatelja`, `narudzbenica`, `ugovor`, `razdoblje`, `prilog` |

Testovi generatora zapisuju XML u `fiskalizacija-eracun/target/ubl`. Koriste ispravljene OIB-e,
datume iz 2026. za HR CIUS 1.0.4 i oglednu oznaku KPD koja nedostaje u primjeru leasinga.

### Aplikacijski odgovor o odbijanju

Na grani `main` kupac može izraditi [aplikacijski odgovor](https://porezna.gov.hr/fiskalizacija/api/dokumenti/206)
za izdavatelja koristeći isti objekt `Odbijanje` kao za prijavu CIS-u. Neobvezni četvrti argument
je šifra poslovne jedinice izdavatelja. Dostava i prijava putem `B2bClient.evidentirajOdbijanje` obavljaju se zasebno.
`ERacunValidator` prihvaća samo Invoice i CreditNote.

```java
var odbijanje = new Odbijanje("123-1-1", LocalDate.of(2026, 7, 10),
        "12345678903", "11111111119", LocalDate.of(2026, 7, 13),
        VrstaRazlogaOdbijanja.U, "Pogrešan iznos PDV-a");
byte[] odgovor = UblOdgovor.odbij("789", LocalTime.of(15, 14, 35), odbijanje);
```

## Rezultati validacije

`UblParser` preslikava polja. Traži jedan BT-5 i provjerava currencyID i decimalni zapis prenesenih iznosa.
Tolerantno čitanje bilježi greške i ostavlja sporne iznose praznima. Zaseban PDV u računovodstvenoj valuti je dopušten.
Za cjelovitu provjeru koristite validator. Za svaki dokument čitajte `verzijaHrPravila()` iz rezultata.
`Iznosi.izracunaj` ne uključuje popuste, troškove i posebno zaokruživanje na razini dokumenta.

Na grani `main` za datume izdavanja od 1. siječnja 2027. provode se samo XSD i EN provjere.
Verzija HR pravila je `null`, a rezultat uključuje upozorenje. Ishod je `NEPOTPUN` ako nema
grešaka, inače je `NEISPRAVAN`. Za izdanje 0.3.0 čekamo da PHIVE objavi pravila 1.0.5.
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

Na grani `main` za TEST provjeru koristite zaseban rezultat. Dostupna je i postojeća metoda `provjera`.
Svaka šalje jedan zahtjev. Pozovite samo jednu. Ishod `GRESKE` uključuje i greške servisa pa provjerite šifre.

```java
var provjera = client.provjeriRacun(racun);
switch (provjera.ishod()) {
    case ISPRAVAN -> System.out.println("v100");
    case GRESKE -> provjera.greske().forEach(g -> System.err.println(g.sifra()));
    case NEPOTVRDEN -> System.err.println(provjera.odgovor().potpisOdgovora());
}
```

`odgovor()` čuva sve izvorne šifre. `greske()` izostavlja v100 i baca iznimku ako potpis nije potvrđen.

`echo` provjerava dostupnost. U TEST-u `client.provjera(racun).provjeraIspravna()` traži potvrđen potpis
i samo v100. Tada je `prihvacen()` i dalje false. Za evidentiranje treba potvrđen odgovor s valjanim JIR-om.
Pri ponovnom slanju sačuvajte izvorni ZKI, osobito nakon zamjene ključa. Kod mješovite grupe provjerite
`poslovnice()` pojedinačno. Izostavljena ili zamijenjena poslovnica uzrokuje `FiskalizacijaException`.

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

CIS može vratiti HTTP 500 samo sa zaglavljem, servisnim greškama (`sXXX`) i potpisom. Kod provjere računa
i dohvata radnog vremena SDK čuva te greške i bez elementa `Racun` ili `PoslovniProstor`.
Prije uporabe izvornih grešaka provjerite `potpisOdgovora()`. Potpisani `s002` daje `RezultatProvjere.Ishod.GRESKE`.
Nepotvrđeni odgovor daje `NEPOTVRDEN`. Rezultat `vXXX` bez računa ostaje neispravan.

SDK prije slanja odbija kombinaciju načina plaćanja `T` i OIB-a primatelja
(`IllegalArgumentException`, s013/181). Pri prelasku na `T` uklonite OIB pozivom
`promijeniPodatkeRacuna(racun, NacinPlacanja.T, null)`.

Obje metode TEST provjere uspoređuju cijeli vraćeni `Racun` s poslanim, uključujući poreze,
naknade i neobvezna polja. Pozitivni v100 traži i isti ID poruke.
Svaki zapis mora sadržavati jednu šifru i poruku u prostoru imena f73. Uz šifre sXXX iz sheme
servis koristi i vXXX.

Dohvat radnog vremena provjerava vraćeni OIB i oznaku poslovnog prostora te strogo čita kalendarske
datume. Nepodudaranje, neispravna struktura provjere ili nemoguć datum uzrokuju `FiskalizacijaException`.
Provjerite HTTP status i sigurno spremljen SOAP odgovor. Te provjere rade i kad je XSD provjera zahtjeva isključena.

| Metoda | Što radi |
|---|---|
| `racun` | fiskalizira račun, vraća JIR |
| `promijeniPodatkeRacuna` | mijenja način plaćanja i OIB kupca isti dan; `null` OIB ga briše |
| `promijeniNacPlac` | mijenja samo način plaćanja; specifikacija je najavljuje za ukidanje |
| `napojnica` | prijavljuje napojnicu uz fiskalizirani račun, najkasnije dva dana nakon izdavanja |
| `prijaviRadnoVrijeme`, `obrisiRadnoVrijeme`, `dohvatiRadnoVrijeme` | radno vrijeme poslovnog prostora |
| `prijaviRadnoVrijemeZaPoslovnice` | radno vrijeme za do 100 poslovnih prostora, s ishodom za svaki u `poslovnice()` |
| `provjeriRacun`, `provjera` | provjerava račun bez evidentiranja; samo testno okruženje |
| `echo` | provjerava je li servis dostupan |

## Spring Boot

B2C zahtijeva RSA. B2B podržava RSA ili EC. Bez aliasa `izP12` traži točno jedan privatni ključ.
Postavite `fiskalizacija.alias=fiskalizacija` ili definirajte vlastiti bean `Potpisivac`. Lozinka spremnika i ključa mora biti ista.

```java
var potpisivac = Potpisivac.izP12(p12, lozinka, "fiskalizacija");
```

Za `p12` predajte `Path` ili `InputStream`. Predani tok zatvorite sami. Nepostojeći ili prazan alias i unos
bez privatnog ključa uzrokuju `IllegalArgumentException`. SDK neće odabrati drugi ključ.

Za samo jedan klijent ili
različite ključeve izostavite `fiskalizacija.okruzenje` i sami definirajte željene klijente kao beanove.
Spring ih zatvara pri gašenju. Nakon zamjene ključa izradite nove klijente i pričekajte dovršetak poziva prije zatvaranja starih.

Pogledajte [osnovnu konfiguraciju](../README.md#spring-boot). Postavka `xsd-validacija` vrijedi za oba klijenta.
Adresu (`adresa`) i vrijeme čekanja (`timeout`, zadano `30s`) postavite zasebno pod `b2b` i `b2c`.

- Za ključ iz HSM-a ili trezora definirajte bean `Potpisivac` umjesto postavke `certifikat`.
- Za proxy ili prilagođeni `sslContext` koristite `B2bClientCustomizer` ili `B2cClientCustomizer`.
- Vlastiti bean `B2bClient` ili `B2cClient` zamjenjuje odgovarajući automatski konfigurirani klijent.

## Testiranje

Na testnom okruženju 31. prosinca 2026. B2C `echo` vratio je poslani tekst. Uz javni Finin DEMO primjer
B2B `ovlastenjaFiskalizacije()` bez OIB-a i B2C `provjera` vratili su HTTP 200 s ispravnim potpisima
odgovora. B2C `provjera` vratila je šifru `v100`. Tim provjerama nismo evidentirali račune.

Istoga dana u ponovljenom testu s istim javnim Fininim DEMO primjerom stigli su potpisani odgovori HTTP 500.
B2C provjera računa i dohvat radnog vremena vratili su `s002`, a B2B upit ovlaštenja bez OIB-a `S003`.
Sva tri potpisa odgovora bila su ispravna. CIS je odbio certifikat zahtjeva. Šifre ne otkrivaju točan
uzrok. Ti pozivi potvrđuju samo obradu grešaka. Raniji v100 prethodi strožim provjerama.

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

**Samo za lokalne testove.** Fina je 31. prosinca 2026. u 13:03:55 CET opozvala FISKAL 102
(serijski broj `14196F056809DFA2EA484C8000F5AB6E`). [Potpisana lista opoziva](https://www.fina.hr/finadigicert/certifikati-za-testiranje-i-demonstraciju/liste-opozvanih-demo-certifikata) i OCSP navode `keyCompromise`.
Taj certifikat nemojte koristiti za CIS TEST. Lokalno potpisivanje ne provjerava opoziv.
B2C integracijski test provjere računa traži potvrđen potpis i samo šifru `v100`. Test dohvata radnog
vremena traži prihvat. Potpisani `s002` ruši oba testa.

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
| [`EvidentiranjeNaplate`](../fiskalizacija-examples/src/main/java/io/github/mmatokovic/fiskalizacija/primjeri/EvidentiranjeNaplate.java) | zahtijeva XML već evidentiranog računa i prijavljuje samo punu naplatu |
| [`FiskalizacijaRacuna`](../fiskalizacija-examples/src/main/java/io/github/mmatokovic/fiskalizacija/primjeri/FiskalizacijaRacuna.java) | fiskalizira račun Fiskalizacije 1.0 i ispisuje JIR, ZKI i poveznicu za QR kod; treba i `FISK_OZN_POS_PR` |

`ValidacijaERacuna` čita datoteku ili neizmijenjeni ogledni račun. `EvidentiranjeERacuna` prima datoteku
ili u ogledni račun unosi `FISK_OIB`, novi broj i današnji datum. Primjer za B2C izrađuje vlastiti račun.
Tri primjera koja šalju podatke koriste postavke za testno okruženje navedene iznad.

Iz korijena repozitorija pokrenite validator u zasebnom JVM-u.

```bash
./mvnw install -DskipTests
./mvnw -pl fiskalizacija-examples exec:exec
```

## Matrica operacija

Lokalne provjere koriste simulirani servis. Stupac primjera navodi službene materijale u tim testovima.
Stupac TEST prikazuje pozive od 31. prosinca 2026. Oznaka ✓ znači potvrđen potpis odgovora.
Crtica znači da provjera nije potvrđena. Nije bilo poziva produkciji.

| API | Operacija | Službeni primjer | Simulirani servis | CIS TEST |
|---|---|---|---|---|
| B2B | `evidentirajERacun` | UBL | da | — |
| B2B | `evidentirajIsporukuZaKojuNijeIzdanERacun` | UBL | da | — |
| B2B | `evidentirajNaplatu` | odbijanje | da | — |
| B2B | `evidentirajOdbijanje` | — | da | — |
| B2B | `ovlastenjaFiskalizacije(oib)` | odgovor | da | — |
| B2B | `ovlastenjaFiskalizacije()` | odgovor | da | 200 ✓ / 500 ✓ S003 |
| B2C | `echo` | — | da | echo |
| B2C | `provjeriRacun / provjera` | prilagođeni XML | da | 200 ✓ v100 / 500 ✓ s002 |
| B2C | `racun` | zahtjev i odgovor | da | — |
| B2C | `promijeniNacPlac` | — | da | — |
| B2C | `promijeniPodatkeRacuna` | — | da | — |
| B2C | `napojnica` | — | da | — |
| B2C | `prijaviRadnoVrijeme` | zahtjev | da | — |
| B2C | `obrisiRadnoVrijeme` | — | da | — |
| B2C | `dohvatiRadnoVrijeme` | odgovor | da | 500 ✓ s002 |
| B2C | `prijaviRadnoVrijemeZaPoslovnice` | odgovor | da | — |

Stvarna provjera v100 izvedena je metodom `provjera`. Nova metoda poziva tu istu metodu.

## Rješavanje problema

| Simptom | Postupak |
|---|---|
| PKCS#12 se ne učitava | Provjerite lozinku i alias privatnog ključa lokalno. Pokrenite `keytool -list -keystore file.p12 -storetype PKCS12` i upišite lozinku na upit. |
| TLS veza ne uspijeva | Provjerite adresu, naziv poslužitelja, sat, lanac povjerenja i proxy. Poslužiteljski TLS certifikat razlikuje se od potpisnika XML-a. |
| `NEPOUZDAN_CERTIFIKAT` | Provjerite okruženje, CN i OIB potpisnika, valjanost i posrednike. Utvrdite ishod prije ponovnog slanja. Ostavite provjeru potpisnika uključenu. |
| `NEDOSTAJE` ili `NEISPRAVAN` | Sigurno spremite izvorni XML. Provjerite mijenja li ga posrednik. Ne ispisujte JIR dok ne utvrdite ishod. |
| Istek vremena ili `httpStatus() == 0` | Dostava je možda uspjela. Sačuvajte izvorne identifikatore i ZKI. Provjerite evidenciju prije ponovnog slanja. |
| SOAP Fault ili neispravan odgovor | Obradite `FiskalizacijaException`. Sigurno spremite status i izvorni odgovor. Podršci šaljite samo anonimizirane podatke. |
| HTTP 500 i S001 na B2B `?wsdl` | GET je vratio potpisanu grešku servisa. Koristite dokumentiranu adresu za SOAP POST. Iz tog GET-a ne može se utvrditi greška potpisivanja. |
| Mješovit ishod poslovnica | Provjerite potpis i povežite `poslovnice()` prema `oznPosPr`. Provjerite ishode koji nedostaju. Nakon ispravka ponovite samo potvrđeno neuspjele prijave. |

## Otvorena pitanja

1. Adresa Fiskalizacije 2.0: `https://cistest.apis-it.hr:8509/FiskalizacijaServiceEprod` (test) i
   `https://cis.porezna-uprava.hr:8509/FiskalizacijaService` (produkcija), ista za eFiskalizaciju i eIzvještavanje
   (specifikacija 2.0, poglavlje 10).
2. Prema [objavljenim certifikatima](https://porezna.gov.hr/fiskalizacija/gotovinski-racuni/tehnicki-podaci/o/certifikati-za-preuzimanje)
   produkcijski potpisnik je `fiskalcis` (Ministarstvo financija, OIB `18683136487`), a testni
   `fiskalcistest` (APIS IT, OIB `02994650199`). Poslužiteljski TLS certifikat služi za uspostavu veze.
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

Uz pouzdani lanac moraju odgovarati CN i OIB. Prije zamjene provjerite nove certifikate.
Za arhivirane odgovore provjerite identitet potpisnika u trenutku primitka. Ne isključujte provjeru potpisnika.

## Paketi javnog API-ja

`fiskalizacija-core` je JPMS modul `io.github.mmatokovic.fiskalizacija`. Javni API su tri paketa:
`io.github.mmatokovic.fiskalizacija` (zajedničko: `Potpisivac`, `Okruzenje`, `FinaCertifikati`, `Oib`, iznimke),
`io.github.mmatokovic.fiskalizacija.b2b` (Fiskalizacija 2.0: `B2bClient`, `UblParser` i podaci poruka) i
`io.github.mmatokovic.fiskalizacija.b2c` (Fiskalizacija 1.0: `B2cClient`, `Zki`, `QrKod` i podaci poruka); paket `io.github.mmatokovic.fiskalizacija.internal` modul ne izvozi i mijenja se bez najave.
Do verzije 1.0.0 javni API se može mijenjati između minor verzija (vidi [CHANGELOG.md](../CHANGELOG.md)).

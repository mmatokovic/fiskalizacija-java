package io.github.mmatokovic.fiskalizacija.eracun;

import com.helger.hrubl.HrUblMarshaller;
import io.github.mmatokovic.fiskalizacija.b2b.PrethodniRacun;
import io.github.mmatokovic.fiskalizacija.eracun.Prilagodba.Naknada;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.AttachmentType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.BillingReferenceType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.CommodityClassificationType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.DeliveryType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.DocumentReferenceType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.OrderReferenceType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.InvoiceLineType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.ItemType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.PeriodType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.PriceType;
import oasis.names.specification.ubl.schema.xsd.invoice_21.InvoiceType;

/** Izrada nepotpisanog dokumenta. Za svaki dokument koristite novu instancu iz {@link #za(ERacun)}. */
public final class UblGenerator {

    private static final String PROFIL = "urn:cen.eu:en16931:2017#compliant#urn:mfin.gov.hr:cius-2025:1.0"
            + "#conformant#urn:mfin.gov.hr:ext-2025:1.0";

    private enum Vrsta {
        RACUN("P1", "380"), PREDUJAM("P4", "386"), KONACNI("P11", "380"),
        STORNO("P4", "384"), ODOBRENJE("P10", "381"), LEASING("P1", "394");

        final String proces;
        final String sifra;

        Vrsta(String proces, String sifra) {
            this.proces = proces;
            this.sifra = sifra;
        }
    }

    private final ERacun racun;
    private Vrsta vrsta = Vrsta.RACUN;
    private PrethodniRacun prethodni;
    private BigDecimal placeno;
    private KategorijaPdv kategorija;
    private String razlog;
    private boolean izdavateljIzvanPdv;
    private boolean poNaplati;
    private String sifraJedinice;
    private String nazivJedinice;
    private String ugovor;
    private String narudzbenica;
    private PeriodType razdoblje;
    private final List<DocumentReferenceType> prilozi = new ArrayList<>();
    private final List<Prilagodba> prilagodbe = new ArrayList<>();
    private Prilagodba naknada;
    private StavkaRacuna povratna;

    private UblGenerator(ERacun racun) {
        this.racun = Objects.requireNonNull(racun);
    }

    public static UblGenerator za(ERacun racun) {
        return new UblGenerator(racun);
    }

    /**
     * Nepotpisani UBL 2.1 Invoice u UTF-8 za kategorije S (5, 13 i 25 %) i Z (0 %).
     * Poslovna pravila provjerite zasebno s {@link ERacunValidator#validiraj(byte[])}.
     */
    public static byte[] generiraj(ERacun racun) {
        return za(racun).generiraj();
    }

    /** Sve stavke moraju biti kategorije AE s istim razlogom prijenosa (BT-120). */
    public static byte[] generirajPrijenosPorezneObveze(ERacun racun, String razlog) {
        return za(racun).prijenosPorezneObveze(razlog).generiraj();
    }

    public UblGenerator prijenosPorezneObveze(String razlog) {
        return porezniPostupak(KategorijaPdv.AE, razlog, false);
    }

    /**
     * Izdavatelj u sustavu PDV-a (VAT) s oslobođenom isporukom.
     * Sve stavke moraju biti kategorije E s istim razlogom oslobođenja (BT-120).
     */
    public static byte[] generirajOslobodeniRacun(ERacun racun, String razlogOslobodenja) {
        return za(racun).oslobodenje(razlogOslobodenja).generiraj();
    }

    /**
     * Izdavatelj izvan sustava PDV-a (FRE). Sve stavke moraju biti kategorije E
     * s istim razlogom oslobođenja (BT-120).
     */
    public static byte[] generirajZaIzdavateljaIzvanPdv(ERacun racun, String razlogOslobodenja) {
        return za(racun).izdavateljIzvanPdv(razlogOslobodenja).generiraj();
    }

    private UblGenerator porezniPostupak(KategorijaPdv kategorija, String razlog, boolean izvanPdv) {
        ERacun.obvezan(razlog, "Razlog (BT-120)");
        if (this.kategorija != null) {
            throw new IllegalStateException("Porezni postupak već je odabran");
        }
        this.kategorija = kategorija;
        this.razlog = razlog;
        this.izdavateljIzvanPdv = izvanPdv;
        return this;
    }

    public UblGenerator neoporezivo(String razlog) {
        return porezniPostupak(KategorijaPdv.O, razlog, false);
    }

    public UblGenerator oslobodenje(String razlog) {
        return porezniPostupak(KategorijaPdv.E, razlog, false);
    }

    public UblGenerator izdavateljIzvanPdv(String razlog) {
        return porezniPostupak(KategorijaPdv.E, razlog, true);
    }

    public UblGenerator obracunPoNaplati() {
        poNaplati = true;
        return this;
    }

    public UblGenerator poslovnaJedinicaPrimatelja(String sifra, String naziv) {
        ERacun.obvezan(sifra, "Šifra poslovne jedinice");
        ERacun.obvezan(naziv, "Naziv poslovne jedinice");
        sifraJedinice = sifra;
        nazivJedinice = naziv;
        return this;
    }

    public UblGenerator narudzbenica(String broj) {
        ERacun.obvezan(broj, "Broj narudžbenice");
        narudzbenica = broj;
        return this;
    }

    public UblGenerator ugovor(String broj) {
        ERacun.obvezan(broj, "Broj ugovora");
        ugovor = broj;
        return this;
    }

    public UblGenerator razdoblje(LocalDate od, LocalDate doDatuma) {
        if (od.isAfter(doDatuma)) {
            throw new IllegalArgumentException("Početak razdoblja je nakon završetka");
        }
        razdoblje = new PeriodType();
        razdoblje.setStartDate(od);
        razdoblje.setEndDate(doDatuma);
        return this;
    }

    public UblGenerator prilog(String oznaka, String nazivDatoteke, String mimeTip, byte[] sadrzaj) {
        ERacun.obvezan(oznaka, "Oznaka priloga");
        ERacun.obvezan(nazivDatoteke, "Naziv datoteke");
        ERacun.obvezan(mimeTip, "MIME tip");
        if (sadrzaj.length == 0) {
            throw new IllegalArgumentException("Prilog je prazan");
        }
        var prilog = new AttachmentType();
        var datoteka = prilog.setEmbeddedDocumentBinaryObject(sadrzaj.clone());
        datoteka.setFilename(nazivDatoteke);
        datoteka.setMimeCode(mimeTip);
        var referenca = new DocumentReferenceType();
        referenca.setID(oznaka);
        referenca.setAttachment(prilog);
        prilozi.add(referenca);
        return this;
    }

    /** Popust na razini dokumenta (BG-20) u eurima. */
    public UblGenerator popust(BigDecimal iznos, BigDecimal stopaPdv, String razlog) {
        return prilagodba(0, false, iznos, stopaPdv, razlog);
    }

    /** Trošak na razini dokumenta (BG-21) u eurima. */
    public UblGenerator trosak(BigDecimal iznos, BigDecimal stopaPdv, String razlog) {
        return prilagodba(0, true, iznos, stopaPdv, razlog);
    }

    /** Redni broj stavke počinje od 1. */
    public UblGenerator popustStavke(int redak, BigDecimal iznos, String razlog) {
        provjeriRedak(redak);
        return prilagodba(redak, false, iznos, null, razlog);
    }

    /** Redni broj stavke počinje od 1. */
    public UblGenerator trosakStavke(int redak, BigDecimal iznos, String razlog) {
        provjeriRedak(redak);
        return prilagodba(redak, true, iznos, null, razlog);
    }

    private void provjeriRedak(int redak) {
        if (redak < 1 || redak > racun.stavke().size()) {
            throw new IllegalArgumentException("Nepostojeća stavka " + redak);
        }
    }

    private UblGenerator prilagodba(int redak, boolean trosak, BigDecimal iznos, BigDecimal stopa, String razlog) {
        if (redak == 0) {
            UblPorezi.hrStopa(stopa);
        }
        prilagodbe.add(new Prilagodba(redak, trosak, iznos, razlog, stopa, null, null, null));
        return this;
    }

    public UblGenerator neoporezivaNaknada(BigDecimal iznos, String naziv) {
        return naknada(Naknada.N, iznos, naziv, null, null);
    }

    public UblGenerator povratnaNaknada(BigDecimal iznos) {
        return naknada(Naknada.POVNAK, iznos, "Povratna naknada", null, null);
    }

    /** Dodaje zasebnu stavku kategorije E s oznakom HR:POVNAK. */
    public UblGenerator povratnaNaknadaNaStavci(StavkaRacuna stavka) {
        if (stavka.kategorija() != KategorijaPdv.E || naknada != null) {
            throw new IllegalArgumentException("Potrebna je jedna povratna naknada kategorije E");
        }
        naknada = new Prilagodba(racun.stavke().size() + 1, true, stavka.neto(), "Povratna naknada",
                BigDecimal.ZERO, Naknada.POVNAK, null, null);
        povratna = stavka;
        return this;
    }

    public UblGenerator porezNaPotrosnju(BigDecimal osnovica, BigDecimal postotak) {
        if (osnovica.signum() <= 0 || postotak.signum() <= 0) {
            throw new IllegalArgumentException("Osnovica i postotak moraju biti pozitivni");
        }
        var iznos = Iznosi.centi(osnovica).multiply(postotak).movePointLeft(2)
                .setScale(2, java.math.RoundingMode.HALF_UP);
        return naknada(Naknada.PP, iznos, "Porez na potrošnju", osnovica, postotak);
    }

    public UblGenerator leasing(BigDecimal ppmv) {
        provjeriVrstu();
        naknada(Naknada.PPMV, ppmv, "Posebni porez na motorna vozila", null, null);
        vrsta = Vrsta.LEASING;
        return this;
    }

    private UblGenerator naknada(Naknada vrsta, BigDecimal iznos, String naziv, BigDecimal osnovica, BigDecimal postotak) {
        if (naknada != null) {
            throw new IllegalStateException("Podržana je jedna posebna naknada po dokumentu");
        }
        naknada = new Prilagodba(0, true, iznos, naziv, BigDecimal.ZERO, vrsta, osnovica, postotak);
        prilagodbe.add(naknada);
        return this;
    }

    /** Vrsta 386. Cijeli iznos računa evidentira se kao već plaćen. */
    public UblGenerator predujam() {
        provjeriVrstu();
        vrsta = Vrsta.PREDUJAM;
        return this;
    }

    public UblGenerator konacniRacun(PrethodniRacun prethodni, BigDecimal predujam) {
        if (predujam.signum() <= 0) {
            throw new IllegalArgumentException("Predujam mora biti pozitivan");
        }
        return vrsta(Vrsta.KONACNI, prethodni).placeniIznos(predujam);
    }

    /** Negativne količine, pozitivne jedinične cijene. */
    public UblGenerator stornoPredujma(PrethodniRacun prethodni) {
        return vrsta(Vrsta.STORNO, prethodni);
    }

    public UblGenerator odobrenje(PrethodniRacun prethodni) {
        return vrsta(Vrsta.ODOBRENJE, prethodni);
    }

    public UblGenerator placeniIznos(BigDecimal iznos) {
        placeno = Objects.requireNonNull(iznos);
        return this;
    }

    private void provjeriVrstu() {
        if (vrsta != Vrsta.RACUN) {
            throw new IllegalStateException("Vrsta dokumenta već je odabrana");
        }
    }

    private UblGenerator vrsta(Vrsta nova, PrethodniRacun referenca) {
        provjeriVrstu();
        Objects.requireNonNull(referenca, "prethodni");
        ERacun.obvezan(referenca.brojDokumenta(), "Broj prethodnog računa");
        Objects.requireNonNull(referenca.datumIzdavanja(), "Datum prethodnog računa");
        vrsta = nova;
        prethodni = referenca;
        return this;
    }

    public byte[] generiraj() {
        if (kategorija != null && (naknada != null || prilagodbe.stream().anyMatch(p -> p.redak() == 0))) {
            throw new IllegalArgumentException("Popusti i troškovi dokumenta podržani su za kategorije S i Z");
        }
        var stavke = new ArrayList<>(racun.stavke());
        if (povratna != null) {
            stavke.add(povratna);
        }
        var iznosi = Iznosi.izracunaj(stavke, placeno, prilagodbe);
        if (vrsta == Vrsta.STORNO && iznosi.iznosSPdv().signum() >= 0) {
            throw new IllegalArgumentException("Storno predujma zahtijeva negativan iznos");
        }
        if (vrsta == Vrsta.PREDUJAM && iznosi.iznosSPdv().signum() <= 0) {
            throw new IllegalArgumentException("Predujam mora biti pozitivan");
        }
        if (vrsta == Vrsta.PREDUJAM || vrsta == Vrsta.STORNO) {
            if (placeno != null && iznosi.zaPlacanje().signum() != 0) {
                throw new IllegalArgumentException("Iznos za plaćanje mora biti nula");
            }
            iznosi = iznosi.podmireno();
        }
        return serijaliziraj(stavke, iznosi);
    }

    private byte[] serijaliziraj(List<StavkaRacuna> stavke, Iznosi iznosi) {
        var dokument = new InvoiceType();
        dokument.setCustomizationID(PROFIL);
        dokument.setProfileID(vrsta.proces);
        dokument.setID(racun.broj());
        dokument.setIssueDate(racun.datumIzdavanja());
        dokument.setIssueTime(racun.vrijemeIzdavanja().withNano(0));
        if (racun.datumDospijeca() != null) {
            dokument.setDueDate(racun.datumDospijeca());
        } else if (vrsta != Vrsta.ODOBRENJE && vrsta != Vrsta.STORNO) {
            throw new IllegalArgumentException("Nedostaje datum dospijeća");
        }
        dokument.setInvoiceTypeCode(vrsta.sifra);
        dokument.setDocumentCurrencyCode("EUR");
        if (narudzbenica != null) {
            var referenca = new OrderReferenceType();
            referenca.setID(narudzbenica);
            dokument.setOrderReference(referenca);
        }
        if (ugovor != null) {
            var referenca = new DocumentReferenceType();
            referenca.setID(ugovor);
            dokument.addContractDocumentReference(referenca);
        }
        if (razdoblje != null) {
            dokument.addInvoicePeriod(razdoblje);
        }
        prilozi.forEach(dokument::addAdditionalDocumentReference);
        if (prethodni != null) {
            var referenca = new DocumentReferenceType();
            referenca.setID(prethodni.brojDokumenta());
            referenca.setIssueDate(prethodni.datumIzdavanja());
            var veza = new BillingReferenceType();
            veza.setInvoiceDocumentReference(referenca);
            dokument.addBillingReference(veza);
        }

        UblDokumenti.stranke(dokument, racun, izdavateljIzvanPdv, kategorija == KategorijaPdv.O,
                sifraJedinice, nazivJedinice);
        if (racun.datumIsporuke() != null) {
            var isporuka = new DeliveryType();
            isporuka.setActualDeliveryDate(racun.datumIsporuke());
            dokument.addDelivery(isporuka);
        }
        dokument.addPaymentMeans(UblDokumenti.placanje(racun.placanje()));
        int redniBroj = 1;
        for (var stavka : stavke) {
            dokument.addInvoiceLine(stavka(redniBroj++, stavka));
        }
        prilagodbe.stream().filter(p -> p.redak() == 0).forEach(p -> dokument.addAllowanceCharge(p.ubl()));
        new UblPorezi(prilagodbe, naknada).dodaj(dokument, iznosi, razlog, poNaplati);

        byte[] xml = vrsta == Vrsta.ODOBRENJE
                ? HrUblMarshaller.creditNote().getAsBytes(UblDokumenti.odobrenjeIz(dokument))
                : HrUblMarshaller.invoice().getAsBytes(dokument);
        if (xml == null) {
            throw new IllegalStateException("Serijalizacija UBL računa nije uspjela");
        }
        return xml;
    }

    private InvoiceLineType stavka(int broj, StavkaRacuna s) {
        ERacun.obvezan(s.naziv(), "Naziv stavke");
        ERacun.obvezan(s.jedinicaMjere(), "Jedinica mjere");
        if ((vrsta != Vrsta.PREDUJAM && vrsta != Vrsta.ODOBRENJE) || s.kpd() != null) {
            ERacun.obvezan(s.kpd(), "KPD");
        }
        boolean povratnaStavka = povratna != null && broj > racun.stavke().size();
        String oznaka = povratnaStavka ? Naknada.POVNAK.oznaka() : hrOznaka(s);
        var stavka = new InvoiceLineType();
        stavka.setID(Integer.toString(broj));
        stavka.setInvoicedQuantity(s.kolicina()).setUnitCode(s.jedinicaMjere());
        stavka.setLineExtensionAmount(Iznosi.neto(s, broj, prilagodbe)).setCurrencyID("EUR");
        prilagodbe.stream().filter(p -> p.redak() == broj).forEach(p -> stavka.addAllowanceCharge(p.ubl()));

        var artikl = new ItemType();
        artikl.setName(s.naziv());
        if (s.kpd() != null) {
            var klasifikacija = new CommodityClassificationType();
            klasifikacija.setItemClassificationCode(s.kpd()).setListID("CG");
            artikl.addCommodityClassification(klasifikacija);
        }
        String razlogStavke = s.kategorija() == KategorijaPdv.AE ? null : razlog;
        var kategorija = UblPorezi.kategorija(s.kategorija(), s.stopa(), povratnaStavka ? naknada.opis() : razlogStavke);
        kategorija.setName(oznaka);
        artikl.addClassifiedTaxCategory(kategorija);
        stavka.setItem(artikl);

        var cijena = new PriceType();
        cijena.setPriceAmount(s.cijena()).setCurrencyID("EUR");
        cijena.setBaseQuantity(s.osnovnaKolicina()).setUnitCode(s.jedinicaMjere());
        stavka.setPrice(cijena);
        return stavka;
    }

    private String hrOznaka(StavkaRacuna stavka) {
        if (kategorija != null) {
            if (stavka.kategorija() != kategorija) {
                throw new IllegalArgumentException("Sve stavke moraju biti kategorije " + kategorija);
            }
            return "HR:" + kategorija;
        }
        if (stavka.kategorija() == KategorijaPdv.Z || stavka.kategorija() == KategorijaPdv.S) {
            return UblPorezi.hrStopa(stavka.stopa());
        }
        throw new IllegalArgumentException("Podržane su kategorije S (5, 13 i 25 %) i Z (0 %)");
    }
}

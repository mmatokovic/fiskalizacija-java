package io.github.mmatokovic.fiskalizacija.eracun;

import io.github.mmatokovic.fiskalizacija.b2b.UblParser;
import org.junit.jupiter.api.Test;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathFactory;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class UblGeneratorTest {

    @Test
    void generiraRacunPdv25() throws Exception {
        var stavka = StavkaRacuna.sPdv("Proizvod", BigDecimal.ONE, "H87", new BigDecimal("100.00"),
                BigDecimal.valueOf(25), "62.20.20");
        byte[] xml = UblGenerator.generiraj(racun(stavka));

        provjeriPrimjer(xml, "eRacun_PDV25.xml");

        var dokument = DocumentBuilderFactory.newDefaultNSInstance().newDocumentBuilder().parse(new ByteArrayInputStream(xml));
        String cbc = "urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2";
        assertThat(dokument.getElementsByTagNameNS(cbc, "IssueTime").item(0).getTextContent()).isEqualTo("12:00:00");
        assertThat(dokument.getElementsByTagNameNS(cbc, "PaymentID").item(0).getTextContent()).isEqualTo("HR00 123456");
    }

    @Test
    void generiraRacunPdv0() throws Exception {
        var stavka = new StavkaRacuna("Proizvod", BigDecimal.ONE, "H87", new BigDecimal("100.00"),
                null, KategorijaPdv.Z, BigDecimal.ZERO, "62.20.20");
        byte[] xml = UblGenerator.generiraj(racun(stavka));
        provjeriPrimjer(xml, "eRacun_PDV0.xml");

        var dokument = DocumentBuilderFactory.newDefaultNSInstance().newDocumentBuilder().parse(new ByteArrayInputStream(xml));
        assertThat(dokument.getElementsByTagNameNS("*", "HRFISK20Data").getLength()).isZero();
        assertThat(dokument.getElementsByTagNameNS("*", "TaxExemptionReason").getLength()).isZero();
    }

    @Test
    void razdvajaNultuIStandardnuStopu() {
        var z = new StavkaRacuna("Proizvod", BigDecimal.ONE, "H87", BigDecimal.TEN,
                null, KategorijaPdv.Z, null, "62.20.20");
        var s = StavkaRacuna.sPdv("Usluga", BigDecimal.ONE, "H87", BigDecimal.TEN,
                BigDecimal.valueOf(25), "62.20.20");
        byte[] xml = UblGenerator.generiraj(racun(z, s));
        var rezultat = ERacunValidator.validiraj(xml);
        assertThat(rezultat.ispravan()).as("%s", rezultat.nalazi()).isTrue();
        var procitani = UblParser.racun(xml);
        assertThat(procitani.raspodjelaPdv()).extracting(p -> p.kategorijaPdv()).containsExactly("Z", "S");
        assertThat(procitani.stavke().getFirst().artiklHrOznakaKategorijaPdv()).isEqualTo("HR:Z");
        assertThat(procitani.ukupanIznos().iznosSPdv()).isEqualByComparingTo("22.50");
    }

    @Test
    void oslobodenaIsporukaIzdavateljaUSustavuPdv() throws Exception {
        var stavka = new StavkaRacuna("Proizvod", BigDecimal.ONE, "H87", new BigDecimal("100.00"),
                null, KategorijaPdv.E, null, "62.20.20");
        String razlog = "Oslobođeno PDV čl...";
        byte[] xml = UblGenerator.generirajOslobodeniRacun(racun(stavka), razlog);
        provjeriPrimjer(xml, "eRacun_Oslobodjeno_PDV.xml");

        var dokument = DocumentBuilderFactory.newDefaultNSInstance().newDocumentBuilder().parse(new ByteArrayInputStream(xml));
        var xpath = XPathFactory.newInstance().newXPath();
        var izdavatelj = dokument.getElementsByTagNameNS("*", "AccountingSupplierParty").item(0);
        assertThat(xpath.evaluate(".//*[local-name()='TaxScheme']/*[local-name()='ID']", izdavatelj))
                .isEqualTo("VAT");
        assertThat(xpath.evaluate(".//*[local-name()='PartyTaxScheme']/*[local-name()='CompanyID']", izdavatelj))
                .isEqualTo("HR12345678903");
        assertThat(xpath.evaluate(".//*[local-name()='PartyLegalEntity']/*[local-name()='CompanyID']", izdavatelj))
                .isEmpty();
        var razlozi = dokument.getElementsByTagNameNS("*", "TaxExemptionReason");
        assertThat(razlozi.getLength()).isEqualTo(3);
        for (int i = 0; i < razlozi.getLength(); i++) {
            assertThat(razlozi.item(i).getTextContent()).isEqualTo(razlog);
        }
    }

    @Test
    void izdavateljIzvanPdv() throws Exception {
        var stavka = new StavkaRacuna("Proizvod", BigDecimal.ONE, "H87", new BigDecimal("100.00"),
                null, KategorijaPdv.E, null, "62.20.20");
        byte[] xml = UblGenerator.generirajZaIzdavateljaIzvanPdv(racun(stavka), "Nije u sustavu PDV čl...");
        provjeriPrimjer(xml, "eRacun_Nije_u_sustavu_PDV.xml");

        var dokument = DocumentBuilderFactory.newDefaultNSInstance().newDocumentBuilder().parse(new ByteArrayInputStream(xml));
        String hr = "urn:mfin.gov.hr:schema:xsd:HRExtensionAggregateComponents-1";
        assertThat(dokument.getElementsByTagNameNS(hr, "HRFISK20Data").getLength()).isOne();
        assertThat(dokument.getElementsByTagNameNS(hr, "OutOfScopeOfVATAmount").item(0).getTextContent()).isEqualTo("0.00");
        var xpath = XPathFactory.newInstance().newXPath();
        var izdavatelj = dokument.getElementsByTagNameNS("*", "AccountingSupplierParty").item(0);
        assertThat(xpath.evaluate(".//*[local-name()='TaxScheme']/*[local-name()='ID']", izdavatelj))
                .isEqualTo("FRE");
        assertThat(xpath.evaluate(".//*[local-name()='PartyLegalEntity']/*[local-name()='CompanyID']", izdavatelj))
                .isEqualTo("12345678903");
    }

    @Test
    void izvanPdvZbrajaSveStavkeIPrenosiRazlog() {
        var stavka = new StavkaRacuna("Usluga", BigDecimal.TWO, "H87", new BigDecimal("12.34"),
                null, KategorijaPdv.E, BigDecimal.ZERO, "62.20.20");
        String razlog = "Izdavatelj nije u sustavu PDV-a";
        byte[] xml = UblGenerator.generirajZaIzdavateljaIzvanPdv(racun(stavka, stavka), razlog);
        var rezultat = ERacunValidator.validiraj(xml);
        assertThat(rezultat.ispravan()).as("%s", rezultat.nalazi()).isTrue();
        var procitani = UblParser.racun(xml);
        assertThat(procitani.raspodjelaPdv()).singleElement().satisfies(p -> {
            assertThat(p.hrOznakaKategorijaPdv()).isEqualTo("HR:E");
            assertThat(p.tekstRazlogaOslobodenja()).isEqualTo(razlog);
            assertThat(p.oporeziviIznos()).isEqualByComparingTo("49.36");
            assertThat(p.iznosPoreza()).isZero();
        });
        assertThat(procitani.ukupanIznos().iznosKojiDospijevaZaPlacanje()).isEqualByComparingTo("49.36");
    }

    @Test
    void oslobodenjeTraziRazlogIKategorijuEZaSveStavke() {
        var e = new StavkaRacuna("Usluga", BigDecimal.ONE, "H87", BigDecimal.TEN,
                null, KategorijaPdv.E, null, "62.20.20");
        var s = StavkaRacuna.sPdv("Proizvod", BigDecimal.ONE, "H87", BigDecimal.TEN,
                BigDecimal.valueOf(25), "62.20.20");
        assertThatIllegalArgumentException().isThrownBy(() -> UblGenerator.generiraj(racun(e)));
        assertThatIllegalArgumentException().isThrownBy(() -> UblGenerator.generirajOslobodeniRacun(racun(e), " "));
        assertThatIllegalArgumentException().isThrownBy(() -> UblGenerator.generirajOslobodeniRacun(racun(e, s), "Razlog"));
        assertThatIllegalArgumentException().isThrownBy(() -> UblGenerator.generirajZaIzdavateljaIzvanPdv(racun(e), " "));
        assertThatIllegalArgumentException().isThrownBy(() -> UblGenerator.generirajZaIzdavateljaIzvanPdv(racun(e, s), "Razlog"));
    }

    private static void provjeriPrimjer(byte[] xml, String ime) {
        var rezultat = ERacunValidator.validiraj(xml);
        assertThat(rezultat.ishod()).as("%s", rezultat.nalazi()).isEqualTo(RezultatValidacije.Ishod.ISPRAVAN);
        var primjer = Primjeri.primjer(ime).getBytes(StandardCharsets.UTF_8);
        assertThat(UblParser.racun(xml)).usingRecursiveComparison()
                .withComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .isEqualTo(UblParser.racun(primjer));
    }

    @Test
    void grupiraStavkePoStopi() {
        var prva = StavkaRacuna.sPdv("Čaj & kava", BigDecimal.TWO, "H87", BigDecimal.TEN,
                new BigDecimal("13.0"), "62.20.20");
        var druga = StavkaRacuna.sPdv("Proizvod", BigDecimal.ONE, "H87", BigDecimal.TEN,
                BigDecimal.valueOf(5), "62.20.20");
        byte[] xml = UblGenerator.generiraj(racun(prva, druga, prva));

        var rezultat = ERacunValidator.validiraj(xml);
        assertThat(rezultat.ispravan()).as("%s", rezultat.nalazi()).isTrue();
        var procitani = UblParser.racun(xml);
        assertThat(procitani.stavke()).hasSize(3);
        assertThat(procitani.stavke().getFirst().artiklNaziv()).isEqualTo("Čaj & kava");
        assertThat(procitani.raspodjelaPdv()).hasSize(2);
        assertThat(procitani.ukupanIznos().iznosSPdv()).isEqualByComparingTo("55.70");
    }

    @Test
    void odbijaNepodrzanuKategoriju() {
        var stavka = new StavkaRacuna("Proizvod", BigDecimal.ONE, "H87", BigDecimal.TEN,
                null, KategorijaPdv.O, null, "62.20.20");
        assertThatIllegalArgumentException().isThrownBy(() -> UblGenerator.generiraj(racun(stavka)));
    }

    private static ERacun racun(StavkaRacuna... stavke) {
        return new ERacun("1-P1-1", LocalDate.of(2026, 12, 1), LocalTime.NOON,
                LocalDate.of(2026, 12, 31), LocalDate.of(2026, 9, 25),
                new ERacun.Stranka("TVRTKA A d.o.o.", "12345678903", "Ulica 1", "ZAGREB", "10000",
                        "Osnovano na trgovačkom sudu, temeljni kapital"),
                new ERacun.Stranka("Tvrtka B d.o.o.", "11111111119", "Ulica 2", "RIJEKA", "51000", null),
                new ERacun.Operater("Operater1", "12345678903"),
                new ERacun.Placanje("HRXXXXXXXXXXXXXXXX", "Opis plaćanja", "HR00 123456"),
                List.of(stavke));
    }
}

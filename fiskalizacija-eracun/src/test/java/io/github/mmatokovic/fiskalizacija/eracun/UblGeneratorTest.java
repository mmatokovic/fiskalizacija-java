package io.github.mmatokovic.fiskalizacija.eracun;

import io.github.mmatokovic.fiskalizacija.b2b.PrethodniRacun;
import io.github.mmatokovic.fiskalizacija.b2b.PrijenosSredstava;
import io.github.mmatokovic.fiskalizacija.b2b.UblParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathFactory;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class UblGeneratorTest {

    @ParameterizedTest
    @ValueSource(ints = {5, 13, 25})
    void generiraRacunSPdv(int stopa) throws Exception {
        var stavka = StavkaRacuna.sPdv("Proizvod", BigDecimal.ONE, "H87", new BigDecimal("100.00"),
                BigDecimal.valueOf(stopa), "62.20.20");
        byte[] xml = UblGenerator.generiraj(racun(stavka));

        provjeriPrimjer(xml, "eRacun_PDV" + stopa + ".xml");

        var dokument = DocumentBuilderFactory.newDefaultNSInstance().newDocumentBuilder().parse(new ByteArrayInputStream(xml));
        String cbc = "urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2";
        assertThat(dokument.getElementsByTagNameNS(cbc, "IssueTime").item(0).getTextContent()).isEqualTo("12:00:00");
        assertThat(dokument.getElementsByTagNameNS(cbc, "PaymentID").item(0).getTextContent()).isEqualTo("HR00 123456");
    }

    @Test
    void prijenosPorezneObveze() throws Exception {
        var stavka = new StavkaRacuna("Proizvod", BigDecimal.ONE, "H87", new BigDecimal("100.00"),
                null, KategorijaPdv.AE, BigDecimal.ZERO, "62.20.20");
        var racun = racun(stavka);
        byte[] xml = UblGenerator.generirajPrijenosPorezneObveze(racun, "Prijenos porezne obveze čl...");
        provjeriPrimjer(xml, "eRacun_Prijenos_porezne_obveze.xml");
        var dokument = DocumentBuilderFactory.newDefaultNSInstance().newDocumentBuilder().parse(new ByteArrayInputStream(xml));
        assertThat(dokument.getElementsByTagNameNS("*", "TaxExemptionReason").getLength()).isOne();
        assertThat(dokument.getElementsByTagNameNS("*", "HRFISK20Data").getLength()).isZero();
        assertThatIllegalArgumentException().isThrownBy(() -> UblGenerator.generirajPrijenosPorezneObveze(racun, " "));
        assertThatIllegalArgumentException().isThrownBy(() -> UblGenerator.generiraj(racun));
    }

    @Test
    void predujamStornoIKonacniRacun() {
        var datum = LocalDate.of(2026, 10, 1);
        var storno = datum.plusMonths(1);
        var prethodni = new PrethodniRacun("15-1-1", datum);
        var predujam = dokument("15-1-1", datum, datum, null, false, "Predujam", 1, 400, null);
        provjeriPrimjer(UblGenerator.za(predujam).predujam().generiraj(), "Racun_za_predujam.xml");

        var negativni = dokument("18-1-1", storno, null, null, false, "Predujam", -1, 400, "62.20.20");
        provjeriPrimjer(UblGenerator.za(negativni).stornoPredujma(prethodni).generiraj(),
                "Storno_racuna_za_predujam_negativni_racun.xml");
        var odobrenje = dokument("18-1-1", storno, null, null, true, "Storno predujma", 1, 400, null);
        provjeriPrimjer(UblGenerator.za(odobrenje).odobrenje(prethodni).placeniIznos(BigDecimal.valueOf(500)).generiraj(),
                "Storno_racuna_za_predujam_odobrenje.xml");

        var konacni = dokument("25-1-1", datum.plusMonths(2), LocalDate.of(2026, 12, 31),
                LocalDate.of(2026, 9, 25), false, "Proizvod", 1, 1200, "62.20.20");
        provjeriPrimjer(UblGenerator.za(konacni).konacniRacun(new PrethodniRacun("18-1-1", storno),
                BigDecimal.valueOf(500)).generiraj(), "Finalni_racun_predujam.xml");
    }

    @Test
    void odobrenje() {
        var datum = LocalDate.of(2026, 12, 1);
        var odobrenje = dokument("2-1-1", datum.plusDays(9), null, null, true, "Storno predujma", 1, 100, null);
        provjeriPrimjer(UblGenerator.za(odobrenje).odobrenje(new PrethodniRacun("1-1-1", datum)).generiraj(),
                "Odobrenje.xml");
    }

    private static ERacun dokument(String broj, LocalDate datum, LocalDate dospijece, LocalDate isporuka,
            boolean odobrenje, String naziv, int kolicina, int cijena, String kpd) {
        var osnovni = racun(StavkaRacuna.sPdv(naziv, BigDecimal.valueOf(kolicina), "H87",
                BigDecimal.valueOf(cijena), BigDecimal.valueOf(25), kpd));
        var izdavatelj = odobrenje ? new ERacun.Stranka("Tvrtka A d.o.o.", "12345678903", "Ulica 1", "ZAGREB",
                "10000", "Tvrtka A d.o.o. osnovana na Trgovačkom sudu u ...") : osnovni.izdavatelj();
        return new ERacun(broj, datum, LocalTime.NOON, dospijece, isporuka, izdavatelj,
                osnovni.primatelj(), osnovni.operater(), osnovni.placanje(), osnovni.stavke());
    }

    @Test
    void neoporeziviRacun() {
        var kamata = new StavkaRacuna("Kamata", BigDecimal.ONE, "H87", new BigDecimal("100.00"),
                null, KategorijaPdv.O, null, "62.20.20");
        provjeriPrimjer(UblGenerator.za(racun(kamata)).neoporezivo("Neoporezivo po čl. ...").generiraj(),
                "Neoporezivi_racun.xml");
    }

    @Test
    void obracunPoNaplatiIPoslovnaJedinica() throws Exception {
        var racun = standardniRacun();
        var poNaplati = UblGenerator.za(racun).obracunPoNaplati().generiraj();
        provjeriPrimjer(poNaplati, "eRacun_PDV25_Obracun_PDV_po_naplati.xml");
        var xml = DocumentBuilderFactory.newDefaultNSInstance().newDocumentBuilder();
        var dokument = xml.parse(new ByteArrayInputStream(poNaplati));
        assertThat(dokument.getElementsByTagNameNS("*", "HRObracunPDVPoNaplati").item(0).getTextContent())
                .isEqualTo("Obračun po naplaćenoj naknadi");
        var jedinica = UblGenerator.za(racun).poslovnaJedinicaPrimatelja("šifra poslovne jedinice",
                "Naziv poslovne jednice").generiraj();
        provjeriPrimjer(jedinica, "eRacun_Poslovna_jedinica.xml");
        assertThat(xml.parse(new ByteArrayInputStream(jedinica)).getElementsByTagNameNS("*", "PartyIdentification")
                .item(0).getTextContent().trim()).isEqualTo("9934:11111111119::HR99:šifra poslovne jedinice");
    }

    @Test
    void prilogUgovorIRazdoblje() throws Exception {
        byte[] prilog = "broj,iznos\n1,100".getBytes(StandardCharsets.UTF_8);
        var xml = UblGenerator.za(standardniRacun()).ugovor("UG-123")
                .narudzbenica("N-1")
                .razdoblje(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30))
                .prilog("A", "podaci.csv", "text/csv", prilog).generiraj();
        var rezultat = ERacunValidator.validiraj(xml);
        assertThat(rezultat.ispravan()).as("%s", rezultat.nalazi()).isTrue();
        assertThat(UblParser.racun(xml).referencaNaUgovor()).isEqualTo("UG-123");
        var dokument = DocumentBuilderFactory.newDefaultNSInstance().newDocumentBuilder().parse(new ByteArrayInputStream(xml));
        assertThat(dokument.getElementsByTagNameNS("*", "OrderReference").item(0).getTextContent().trim())
                .isEqualTo("N-1");
        var zapis = dokument.getElementsByTagNameNS("*", "EmbeddedDocumentBinaryObject").item(0);
        assertThat(java.util.Base64.getDecoder().decode(zapis.getTextContent())).isEqualTo(prilog);
    }

    private static ERacun standardniRacun() {
        return racun(StavkaRacuna.sPdv("Proizvod", BigDecimal.ONE, "H87", BigDecimal.valueOf(100),
                BigDecimal.valueOf(25), "62.20.20"));
    }

    @Test
    void neIspisujePodatkeRacuna() {
        var racun = standardniRacun();
        assertThat(racun).hasToString("ERacun[...]");
        assertThat(racun.izdavatelj()).hasToString("Stranka[...]");
        assertThat(racun.operater()).hasToString("Operater[...]");
        assertThat(racun.placanje()).hasToString("Placanje[...]");
        assertThat(new PrijenosSredstava("IBAN", "Naziv", "BIC")).hasToString("PrijenosSredstava[...]");
    }

    @Test
    void osnovicaPorezaNaPotrosnjuImaNajviseDvijeDecimale() {
        var xml = UblGenerator.za(standardniRacun()).porezNaPotrosnju(new BigDecimal("100.000"), BigDecimal.valueOf(3))
                .generiraj();
        var rezultat = ERacunValidator.validiraj(xml);
        assertThat(rezultat.ispravan()).as("%s", rezultat.nalazi()).isTrue();
        assertThat(UblParser.racun(xml).ukupanIznos().iznosSPdv()).isEqualByComparingTo("128.00");
    }

    @Test
    void posebneNaknade() {
        var racun = standardniRacun();
        provjeriPrimjer(UblGenerator.za(racun).neoporezivaNaknada(BigDecimal.TEN, "Turistička pristojba").generiraj(),
                "eRacun_PDV25_i_Neoporeziva_naknada_trosak.xml");
        provjeriPrimjer(UblGenerator.za(racun).povratnaNaknada(BigDecimal.valueOf(5)).generiraj(),
                "eRacun_PDV_NEOP_POVRATNA_NAKNADA_trosak.xml");
        provjeriPrimjer(UblGenerator.za(racun).porezNaPotrosnju(BigDecimal.valueOf(100), BigDecimal.valueOf(3)).generiraj(),
                "eRacun_PDV_NEOP_PP_trosak.xml");
        var naknada = new StavkaRacuna("Povratna naknada", BigDecimal.ONE, "H87", BigDecimal.valueOf(5),
                null, KategorijaPdv.E, null, "22.22.19");
        provjeriPrimjer(UblGenerator.za(racun).povratnaNaknadaNaStavci(naknada).generiraj(),
                "eRacun_PDV_NEOP_POVRATNA_NAKNADA_stavka.xml");
    }

    @Test
    void leasingSPpmv() {
        var datum = LocalDate.of(2026, 10, 1);
        var racun = dokument("15-1-1", datum, datum, null, false, "Automobil", 1, 10000, "29.10.21");
        var xml = UblGenerator.za(racun).leasing(BigDecimal.valueOf(2000)).generiraj();
        var primjer = Primjeri.primjer("Racun_za_leasing_PDV_PPMV_aktivacija.xml")
                .replace("<cac:ClassifiedTaxCategory>", """
                        <cac:CommodityClassification>
                            <cbc:ItemClassificationCode listID="CG">29.10.21</cbc:ItemClassificationCode>
                        </cac:CommodityClassification>
                        <cac:ClassifiedTaxCategory>""");
        usporedi(xml, primjer, "Racun_za_leasing_PDV_PPMV_aktivacija.xml");
    }

    @Test
    void popustiITroskovi() {
        var xml = UblGenerator.za(standardniRacun())
                .popustStavke(1, BigDecimal.TEN, "Rabat")
                .trosakStavke(1, BigDecimal.TWO, "Pakiranje")
                .popust(BigDecimal.valueOf(5), BigDecimal.valueOf(25), "Popust")
                .trosak(BigDecimal.valueOf(3), BigDecimal.valueOf(25), "Dostava").generiraj();
        var rezultat = ERacunValidator.validiraj(xml);
        assertThat(rezultat.ispravan()).as("%s", rezultat.nalazi()).isTrue();
        var racun = UblParser.racun(xml);
        assertThat(racun.stavke().getFirst().neto()).isEqualByComparingTo("92");
        assertThat(racun.ukupanIznos().iznosBezPdv()).isEqualByComparingTo("90");
        assertThat(racun.ukupanIznos().iznosSPdv()).isEqualByComparingTo("112.50");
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
        usporedi(xml, Primjeri.primjer(ime), ime);
    }

    private static void usporedi(byte[] xml, String predlozak, String ime) {
        var rezultat = ERacunValidator.validiraj(xml);
        assertThat(rezultat.ishod()).as("%s", rezultat.nalazi()).isEqualTo(RezultatValidacije.Ishod.ISPRAVAN);
        var primjer = predlozak.getBytes(StandardCharsets.UTF_8);
        assertThat(UblParser.racun(xml)).usingRecursiveComparison()
                .withComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .isEqualTo(UblParser.racun(primjer));
        try {
            var mapa = Files.createDirectories(Path.of("target", "ubl"));
            Files.write(mapa.resolve(ime), xml);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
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
    void viseNaknadaIReferenci() {
        var prvi = new PrethodniRacun("1-1-1", LocalDate.of(2026, 9, 15));
        var drugi = new PrethodniRacun("2-1-1", LocalDate.of(2026, 9, 20));
        var generator = UblGenerator.za(standardniRacun()).prethodniRacun(prvi).prethodniRacun(drugi)
                .povratnaNaknada(BigDecimal.ONE).povratnaNaknada(BigDecimal.TWO)
                .porezNaPotrosnju(BigDecimal.valueOf(100), BigDecimal.valueOf(3));
        assertThatIllegalArgumentException().isThrownBy(() -> generator.prethodniRacun(prvi));
        var xml = generator.generiraj();
        var rezultat = ERacunValidator.validiraj(xml);
        assertThat(rezultat.ispravan()).as("%s", rezultat.nalazi()).isTrue();
        var racun = UblParser.racun(xml);
        assertThat(racun.prethodniRacuni()).containsExactly(prvi, drugi);
        assertThat(racun.ukupanIznos().iznosSPdv()).isEqualByComparingTo("131.00");
        assertThat(new String(xml, StandardCharsets.UTF_8)).contains("HR:POVNAK", "HR:PP", ">6.00<");
    }

    @Test
    void provjeravaKonacniPlaceniIznos() {
        var ref = new PrethodniRacun("1-1-1", LocalDate.of(2026, 10, 1));
        var generator = UblGenerator.za(standardniRacun()).konacniRacun(ref, BigDecimal.valueOf(40));
        var iznos = UblParser.racun(generator.generiraj()).ukupanIznos();
        assertThat(iznos.iznosKojiDospijevaZaPlacanje()).isEqualByComparingTo("85");
        assertThatIllegalArgumentException().isThrownBy(() -> generator.placeniIznos(BigDecimal.valueOf(-40)).generiraj());
        assertThatIllegalArgumentException().isThrownBy(() -> generator.placeniIznos(BigDecimal.ZERO).generiraj());
        assertThatIllegalArgumentException().isThrownBy(() -> UblGenerator.za(standardniRacun())
                .placeniIznos(BigDecimal.ONE.negate()).generiraj());
    }

    @Test
    void odbijaNeispravneKombinacije() {
        var racun = standardniRacun();
        var ref = new PrethodniRacun("1-1-1", LocalDate.of(2026, 10, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> UblGenerator.za(racun).stornoPredujma(ref).generiraj());
        assertThatIllegalArgumentException().isThrownBy(() -> UblGenerator.za(racun).konacniRacun(ref, BigDecimal.ZERO));
        assertThatIllegalArgumentException().isThrownBy(() -> UblGenerator.za(racun).popustStavke(0, BigDecimal.ONE, "Rabat"));
        assertThatIllegalArgumentException().isThrownBy(() -> UblGenerator.za(racun).prijenosPorezneObveze("Razlog").generiraj());
        assertThatIllegalArgumentException().isThrownBy(() -> UblGenerator.za(racun).povratnaNaknada(new BigDecimal("1.234")));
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

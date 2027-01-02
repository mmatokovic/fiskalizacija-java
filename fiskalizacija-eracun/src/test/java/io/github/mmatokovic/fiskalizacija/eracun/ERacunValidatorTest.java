package io.github.mmatokovic.fiskalizacija.eracun;

import io.github.mmatokovic.fiskalizacija.b2b.UblException;
import io.github.mmatokovic.fiskalizacija.b2b.UblParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.stream.Stream;

import static io.github.mmatokovic.fiskalizacija.eracun.Primjeri.primjer;
import static io.github.mmatokovic.fiskalizacija.eracun.Primjeri.putanja;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ERacunValidatorTest {

    // Službeni primjer stariji od pravila 1.0.4, koja traže KPD klasifikaciju na svakoj stavci.
    private static final String BEZ_KPD = "Racun_za_leasing_PDV_PPMV_aktivacija.xml";

    @ParameterizedTest
    @ValueSource(strings = {"eRacun_PDV25.xml", "Odobrenje.xml"})
    @SuppressWarnings("deprecation")
    void biraPravilaPremaDatumuDokumenta(String ime) {
        var predlozak = primjer(ime).replaceFirst("<cbc:IssueDate>[^<]+", "<cbc:IssueDate>2026-12-31");
        var novi = predlozak.replaceFirst("2026-12-31", "2027-01-01");
        var r = ERacunValidator.validiraj(novi.getBytes(StandardCharsets.UTF_8));
        assertEquals(RezultatValidacije.Ishod.NEPOTPUN, r.ishod());
        assertNull(r.verzijaHrPravila());
        assertFalse(r.ispravan());
        var nalazi = List.copyOf(r.nalazi());
        assertEquals(r, new RezultatValidacije(nalazi, r.verzijaHrPravila(), r.ishod()));
        assertEquals(r, RezultatValidacije.sazmiNalaze(nalazi));
        assertEquals(r, new RezultatValidacije(nalazi));
        assertTrue(r.upozorenja().stream().anyMatch(n -> n.sloj() == Nalaz.Sloj.HR_CIUS && n.poruka().contains("2027")));
        assertTrue(ERacunValidator.validiraj(predlozak.getBytes(StandardCharsets.UTF_8)).ispravan());
    }

    @Test
    void bezHrPravilaOmotnicaZadrzavaGreskeIznosa() {
        String sadrzaj = primjer("eRacun_PDV25.xml").replaceFirst("<\\?xml[^>]*\\?>", "")
                .replaceFirst("<cbc:IssueDate>[^<]+", "<cbc:IssueDate>2027-01-01")
                .replaceFirst("(<cbc:PayableAmount[^>]*>)[^<]+", "$1 999.00");
        String xml = "<StandardBusinessDocument xmlns=\"http://www.unece.org/cefact/namespaces/StandardBusinessDocumentHeader\">"
                + "<StandardBusinessDocumentHeader/>" + sadrzaj + "</StandardBusinessDocument>";
        var r = ERacunValidator.validiraj(xml.getBytes(StandardCharsets.UTF_8));
        assertEquals(RezultatValidacije.Ishod.NEISPRAVAN, r.ishod());
        assertNull(r.verzijaHrPravila());
        assertTrue(r.greske().stream().anyMatch(n -> n.sloj() == Nalaz.Sloj.EN_16931));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("sluzbeniPrimjeri")
    void sluzbeniPrimjeriSuIspravni(String ime) {
        var r = ERacunValidator.validiraj(primjer(ime).getBytes(StandardCharsets.UTF_8));

        assertTrue(r.ispravan(), ime + ": " + r.greske());
        assertEquals(RezultatValidacije.Ishod.ISPRAVAN, r.ishod());
        assertEquals("1.0.4", r.verzijaHrPravila());
    }

    private static Stream<String> sluzbeniPrimjeri() throws IOException {
        try (var s = Files.list(putanja("/primjeri/eracuni"))) {
            var imena = s.sorted().map(p -> p.getFileName().toString()).toList();
            assertEquals(20, imena.size());
            return imena.stream().filter(ime -> !BEZ_KPD.equals(ime));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void nepoznatElementHrvatskeEkstenzijeJeNeispravan(boolean omotnica) {
        String xml = primjer("eRacun_PDV_NEOP_PP_trosak.xml")
                .replace("</hrextac:HRFISK20Data>", "<hrextac:NepoznatElement>1</hrextac:NepoznatElement></hrextac:HRFISK20Data>");
        if (omotnica) {
            xml = "<StandardBusinessDocument xmlns=\"http://www.unece.org/cefact/namespaces/StandardBusinessDocumentHeader\">"
                    + "<StandardBusinessDocumentHeader/>" + xml.replaceFirst("<\\?xml[^>]*\\?>", "")
                    + "</StandardBusinessDocument>";
        }
        assertNeispravnaHrEkstenzija(xml);
    }

    @Test
    void ispravanIshodNeSmijeImatiGreske() {
        var nalazi = List.of(new Nalaz(Nalaz.Razina.GRESKA, null, "x", null));
        assertThrows(IllegalArgumentException.class,
                () -> new RezultatValidacije(nalazi, null, RezultatValidacije.Ishod.ISPRAVAN));
        assertEquals(RezultatValidacije.Ishod.NEISPRAVAN, RezultatValidacije.sazmiNalaze(nalazi).ishod());
        assertEquals(RezultatValidacije.Ishod.NEPOTPUN, RezultatValidacije.sazmiNalaze(List.of()).ishod());
    }

    @Test
    void hrvatskaEkstenzijaOdobrenjaSeProvjeravaPremaXsd() {
        String xml = primjer("Odobrenje.xml").replace("<ext:UBLExtensions>", """
                <ext:UBLExtensions>
                  <ext:UBLExtension>
                    <ext:ExtensionContent>
                      <hr:HRFISK20Data xmlns:hr="urn:mfin.gov.hr:schema:xsd:HRExtensionAggregateComponents-1">
                        <hr:NepoznatElement>1</hr:NepoznatElement>
                      </hr:HRFISK20Data>
                    </ext:ExtensionContent>
                  </ext:UBLExtension>
                """);
        assertNeispravnaHrEkstenzija(xml);
    }

    private static void assertNeispravnaHrEkstenzija(String xml) {
        var r = ERacunValidator.validiraj(xml.getBytes(StandardCharsets.UTF_8));
        assertEquals(RezultatValidacije.Ishod.NEISPRAVAN, r.ishod());
        assertTrue(r.greske().stream().anyMatch(n -> n.sloj() == Nalaz.Sloj.XSD
                && n.poruka().contains("NepoznatElement")), r.greske().toString());
    }

    @Test
    void primjerBezKpdKlasifikacijeKrsiHrBr25() {
        var r = ERacunValidator.validiraj(primjer(BEZ_KPD).getBytes(StandardCharsets.UTF_8));

        assertEquals(List.of("HR-BR-25"), r.greske().stream().map(Nalaz::pravilo).toList());
        assertEquals(Nalaz.Sloj.HR_CIUS, r.greske().getFirst().sloj());
        assertEquals("1.0.4", r.verzijaHrPravila());
        assertEquals(RezultatValidacije.Ishod.NEISPRAVAN, r.ishod());
    }

    @Test
    void pogresnaShemaKpdKlasifikacijeKrsiHrBr25() {
        String xml = primjer("eRacun_PDV25.xml")
                .replace("listID=\"CG\">62.20.20", "listID=\"ZZ\">62.20.20");

        var r = ERacunValidator.validiraj(xml.getBytes(StandardCharsets.UTF_8));

        assertTrue(r.greske().stream().anyMatch(n -> "HR-BR-25".equals(n.pravilo())), r.greske().toString());
    }

    @ParameterizedTest(name = "KPD {0}: {1}")
    @CsvSource({"63.10.20, true", "58.29.50, false"})
    void kpdSeProvjeravaPremaSifrarniku104(String kpd, boolean ispravan) {
        String xml = primjer("eRacun_PDV25.xml").replace("62.20.20", kpd);

        var r = ERacunValidator.validiraj(xml.getBytes(StandardCharsets.UTF_8));

        assertEquals(ispravan, r.ispravan(), r.greske().toString());
        assertEquals(!ispravan, r.greske().stream().anyMatch(n -> "HR-BR-CL-2".equals(n.pravilo())));
    }

    @Test
    void greskaNavodiPraviloILokaciju() {
        String xml = primjer("eRacun_PDV25.xml").replace("<cbc:ID>1-P1-1</cbc:ID>", "<cbc:ID></cbc:ID>");

        var r = ERacunValidator.validiraj(xml.getBytes(StandardCharsets.UTF_8));

        assertFalse(r.ispravan());
        assertTrue(r.greske().stream().allMatch(n -> n.poruka() != null && !n.poruka().isBlank()), r.greske().toString());
        assertTrue(r.greske().stream().anyMatch(n -> n.pravilo() != null && n.lokacija() != null), r.greske().toString());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"eRacun_PDV25.xml", "Odobrenje.xml"})
    void eRacunUStandardBusinessDocumentOmotnici(String ime) {
        String ubl = primjer(ime).replaceFirst("<\\?xml[^>]*\\?>", "");
        String sbd = "<StandardBusinessDocument xmlns=\"http://www.unece.org/cefact/namespaces/StandardBusinessDocumentHeader\">"
                + "<StandardBusinessDocumentHeader/>" + ubl + "</StandardBusinessDocument>";

        assertTrue(ERacunValidator.validiraj(sbd.getBytes(StandardCharsets.UTF_8)).ispravan());
    }

    @Test
    void razlikujeXsdIEn16931Nalaze() {
        String xml = primjer("eRacun_PDV25.xml");
        var xsd = ERacunValidator.validiraj(xml.replace("125.00</cbc:PayableAmount>", "abc</cbc:PayableAmount>")
                .getBytes(StandardCharsets.UTF_8));
        assertEquals(RezultatValidacije.Ishod.NEISPRAVAN, xsd.ishod());
        assertTrue(xsd.greske().stream().anyMatch(n -> n.sloj() == Nalaz.Sloj.XSD), xsd.greske().toString());

        var en = ERacunValidator.validiraj(xml.replace("125.00</cbc:PayableAmount>", "126.00</cbc:PayableAmount>")
                .getBytes(StandardCharsets.UTF_8));
        assertFalse(en.ispravan());
        assertTrue(en.greske().stream().anyMatch(n -> n.sloj() == Nalaz.Sloj.EN_16931
                && "BR-CO-16".equals(n.pravilo())), en.greske().toString());
    }

    @Test
    void odbijaDvosmisleneIProizvoljneOmotnice() {
        String invoice = primjer("eRacun_PDV25.xml").replaceFirst("<\\?xml[^>]*\\?>", "");
        String creditNote = primjer("Odobrenje.xml").replaceFirst("<\\?xml[^>]*\\?>", "");
        String sbd = "<StandardBusinessDocument xmlns=\"http://www.unece.org/cefact/namespaces/StandardBusinessDocumentHeader\">";
        String header = "<StandardBusinessDocumentHeader/>";
        for (String xml : List.of(
                "<a>" + invoice + "</a>",
                "<StandardBusinessDocument>" + header + invoice + "</StandardBusinessDocument>",
                sbd + invoice + "</StandardBusinessDocument>",
                sbd + header + creditNote + invoice + "</StandardBusinessDocument>",
                sbd + header + "<a>" + invoice + "</a></StandardBusinessDocument>",
                sbd + "<StandardBusinessDocumentHeader>" + invoice + "</StandardBusinessDocumentHeader></StandardBusinessDocument>")) {
            byte[] bytes = xml.getBytes(StandardCharsets.UTF_8);
            var rezultat = ERacunValidator.validiraj(bytes);
            assertFalse(rezultat.ispravan());
            assertEquals(Nalaz.Sloj.OMOTNICA, rezultat.greske().getFirst().sloj());
            assertNull(rezultat.verzijaHrPravila());
            assertThrows(UblException.class, () -> UblParser.racun(bytes));
        }
    }

    @Test
    void dokumentKojiNijeERacun() {
        assertEquals(1, ERacunValidator.validiraj("nije xml".getBytes(StandardCharsets.UTF_8)).greske().size());
        assertEquals(List.of("Dokument ne sadrži UBL Invoice ni CreditNote"),
                ERacunValidator.validiraj("<a/>".getBytes(StandardCharsets.UTF_8)).greske().stream().map(Nalaz::poruka).toList());
    }

    @Test
    void ogranicavaDubinuXmlDokumenta() {
        String xml = "<a>".repeat(257) + "</a>".repeat(257);
        var r = ERacunValidator.validiraj(xml.getBytes(StandardCharsets.UTF_8));

        assertFalse(r.ispravan());
        assertTrue(r.greske().getFirst().poruka().startsWith("Neispravan XML:"));
        assertEquals(Nalaz.Sloj.XML, r.greske().getFirst().sloj());
        assertNull(r.verzijaHrPravila());
    }

    @Test
    void neDopustaDoctype() {
        var r = ERacunValidator.validiraj("<!DOCTYPE a><a/>".getBytes(StandardCharsets.UTF_8));

        assertFalse(r.ispravan());
        assertTrue(r.greske().getFirst().poruka().startsWith("Neispravan XML:"));
        assertEquals(Nalaz.Sloj.XML, r.greske().getFirst().sloj());
        assertNull(r.verzijaHrPravila());
    }
}

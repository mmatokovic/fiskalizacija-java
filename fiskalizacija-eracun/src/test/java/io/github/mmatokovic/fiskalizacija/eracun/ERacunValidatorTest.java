package io.github.mmatokovic.fiskalizacija.eracun;

import com.helger.diagnostics.error.list.ErrorList;
import com.helger.io.resource.ClassPathResource;
import com.helger.phive.api.EValidationType;
import com.helger.phive.api.artefact.ValidationArtefact;
import com.helger.phive.api.result.ValidationResult;
import com.helger.phive.api.result.ValidationResultList;
import com.helger.phive.api.validity.EExtendedValidity;
import io.github.mmatokovic.fiskalizacija.b2b.UblException;
import io.github.mmatokovic.fiskalizacija.b2b.UblParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ERacunValidatorTest {

    // Službeni primjer stariji od pravila 1.0.4, koja traže KPD klasifikaciju na svakoj stavci.
    private static final String BEZ_KPD = "Racun_za_leasing_PDV_PPMV_aktivacija.xml";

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
        assertFalse(new RezultatValidacije(nalazi).ispravan());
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
    void praznaValidacijaNijeUspjesna() {
        var r = ERacunValidator.rezultat(ValidationResultList.createNoSource(), "1.0.4");

        assertEquals(RezultatValidacije.Ishod.NEPOTPUN, r.ishod());
        assertFalse(r.ispravan());
        assertTrue(r.greske().isEmpty());
    }

    @Test
    void neprimijenjenObvezanSlojNijeUspjesnaValidacija() {
        var rezultati = ValidationResultList.createNoSource();
        rezultati.add(new ValidationResult(new ValidationArtefact(EValidationType.XSD, new ClassPathResource("invoice.xsd")),
                new ErrorList(), EExtendedValidity.VALID, Duration.ZERO));
        rezultati.add(new ValidationResult(new ValidationArtefact(EValidationType.SCHEMATRON_XSLT2,
                new ClassPathResource("EN16931-UBL-validation.xslt")), new ErrorList(), EExtendedValidity.VALID, Duration.ZERO));
        rezultati.add(ValidationResult.createNotApplicableResult(new ValidationArtefact(EValidationType.SCHEMATRON_XSLT2,
                new ClassPathResource("HR-CIUS-EXT-EN16931-UBL.xslt")), Duration.ZERO));

        assertTrue(rezultati.getOverallValidity().isValid());
        var r = ERacunValidator.rezultat(rezultati, "1.0.4");
        assertEquals(RezultatValidacije.Ishod.NEPOTPUN, r.ishod());
        assertFalse(r.ispravan());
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

    private static String primjer(String ime) {
        try {
            return uskladi(Files.readString(putanja("/primjeri/eracuni/" + ime)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Službeni primjeri datirani su 2025., a HR-BR-40 traži datum izdavanja od 2026., i koriste OIB 12345678901 s
     * neispravnom kontrolnom znamenkom (HR-BR-9, HR-BR-53).
     */
    private static String uskladi(String xml) {
        return xml.replace(">2025-", ">2026-").replace("12345678901", "12345678903");
    }

    private static Path putanja(String resurs) {
        try {
            return Path.of(Objects.requireNonNull(ERacunValidatorTest.class.getResource(resurs), resurs).toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }
}

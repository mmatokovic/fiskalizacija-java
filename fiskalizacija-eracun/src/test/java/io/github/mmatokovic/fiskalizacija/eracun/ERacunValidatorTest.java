package io.github.mmatokovic.fiskalizacija.eracun;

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
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ERacunValidatorTest {

    // Službeni primjer stariji od pravila 1.0.4, koja traže KPD klasifikaciju na svakoj stavci.
    private static final String BEZ_KPD = "Racun_za_leasing_PDV_PPMV_aktivacija.xml";

    @ParameterizedTest(name = "{0}")
    @MethodSource("sluzbeniPrimjeri")
    void sluzbeniPrimjeriSuIspravni(String ime) {
        var r = ERacunValidator.validiraj(primjer(ime).getBytes(StandardCharsets.UTF_8));

        assertTrue(r.ispravan(), ime + ": " + r.greske());
    }

    private static Stream<String> sluzbeniPrimjeri() throws IOException {
        try (var s = Files.list(putanja("/primjeri/eracuni"))) {
            var imena = s.sorted().map(p -> p.getFileName().toString()).toList();
            assertEquals(20, imena.size());
            return imena.stream().filter(ime -> !BEZ_KPD.equals(ime));
        }
    }

    @Test
    void primjerBezKpdKlasifikacijeKrsiHrBr25() {
        var r = ERacunValidator.validiraj(primjer(BEZ_KPD).getBytes(StandardCharsets.UTF_8));

        assertEquals(List.of("HR-BR-25"), r.greske().stream().map(Nalaz::pravilo).toList());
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
    }

    @Test
    void neDopustaDoctype() {
        var r = ERacunValidator.validiraj("<!DOCTYPE a><a/>".getBytes(StandardCharsets.UTF_8));

        assertFalse(r.ispravan());
        assertTrue(r.greske().getFirst().poruka().startsWith("Neispravan XML:"));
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

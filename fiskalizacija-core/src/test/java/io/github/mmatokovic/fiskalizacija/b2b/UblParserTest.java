package io.github.mmatokovic.fiskalizacija.b2b;

import io.github.mmatokovic.fiskalizacija.Primjeri;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UblParserTest {

    @ParameterizedTest(name = "{0}")
    @MethodSource("sluzbeniPrimjeri")
    void sviSluzbeniPrimjeriSeCitajuBezGresaka(String ime) {
        assertNotNull(UblParser.racun(Primjeri.eRacun(ime)));
    }

    private static Stream<String> sluzbeniPrimjeri() {
        var primjeri = Primjeri.eRacuni();
        assertEquals(20, primjeri.size());
        return primjeri.stream().map(p -> p.getFileName().toString());
    }

    @Test
    void finalniRacunZaPredujamMapiraSvaPolja() {
        var r = UblParser.racun(Primjeri.eRacun("Finalni_racun_predujam.xml"));

        assertEquals("25-1-1", r.brojDokumenta());
        assertEquals(LocalDate.of(2026, 12, 1), r.datumIzdavanja());
        assertEquals("380", r.vrstaDokumenta());
        assertEquals("EUR", r.valuta());
        assertEquals(LocalDate.of(2026, 12, 31), r.datumDospijecaPlacanja());
        assertEquals("P11", r.vrstaPoslovnogProcesa());
        assertEquals(LocalDate.of(2026, 9, 25), r.datumIsporuke());
        assertEquals(java.util.List.of(new PrethodniRacun("18-1-1", LocalDate.of(2026, 11, 1))), r.prethodniRacuni());
        assertEquals("TVRTKA A d.o.o.", r.izdavatelj().ime());
        assertEquals(Primjeri.OIB, r.izdavatelj().oibPorezniBroj());
        assertEquals(Primjeri.OIB, r.izdavatelj().oibOperatera());
        assertEquals("Tvrtka B d.o.o.", r.primatelj().ime());
        assertEquals("11111111119", r.primatelj().oibPorezniBroj());
        assertEquals("HRXXXXXXXXXXXXXXXX", r.prijenosiSredstava().get(0).identifikatorRacunaZaPlacanje());

        var u = r.ukupanIznos();
        assertEquals(new BigDecimal("1200.00"), u.neto());
        assertEquals(new BigDecimal("1200.00"), u.iznosBezPdv());
        assertEquals(new BigDecimal("300.00"), u.pdv());
        assertEquals(new BigDecimal("1500.00"), u.iznosSPdv());
        assertEquals(new BigDecimal("500.00"), u.placeniIznos());
        assertEquals(new BigDecimal("1000.00"), u.iznosKojiDospijevaZaPlacanje());

        var s = r.stavke().get(0);
        assertEquals("Proizvod", s.artiklNaziv());
        assertEquals("HR:PDV25", s.artiklHrOznakaKategorijaPdv());
        assertEquals(new KlasifikacijaArtikla("62.20.20", "CG", null), s.klasifikacije().get(0));
        assertFalse(r.indikatorKopije());
    }

    @Test
    void predujamNemaKlasifikacijeArtikla() {
        var xml = new String(Primjeri.eRacun("eRacun_PDV25.xml"), StandardCharsets.UTF_8)
                .replaceFirst("<cbc:InvoiceTypeCode>380</cbc:InvoiceTypeCode>", "<cbc:InvoiceTypeCode>386</cbc:InvoiceTypeCode>");

        var r = UblParser.racun(xml.getBytes(StandardCharsets.UTF_8));

        assertEquals("386", r.vrstaDokumenta());
        assertTrue(r.stavke().stream().allMatch(st -> st.klasifikacije().isEmpty()));
    }

    @Test
    void odobrenjeSeCitaKaoCreditNote() {
        var r = UblParser.racun(Primjeri.eRacun("Odobrenje.xml"));

        assertEquals("381", r.vrstaDokumenta());
        assertFalse(r.stavke().isEmpty());
        assertNotNull(r.stavke().get(0).kolicina());
    }

    @Test
    void hrRascLambaPdvaImaPrednostNadStandardnom() {
        var r = UblParser.racun(Primjeri.eRacun("eRacun_PDV_NEOP_PP_trosak.xml"));

        assertTrue(r.raspodjelaPdv().stream().allMatch(rp -> rp.hrOznakaKategorijaPdv() != null),
                "raspodjela mora doći iz HRFISK20Data proširenja: " + r.raspodjelaPdv());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"eRacun_PDV25.xml", "Odobrenje.xml"})
    void racunOmotanUStandardBusinessDocumentSeCita(String ime) {
        String ubl = new String(Primjeri.eRacun(ime), StandardCharsets.UTF_8).replaceFirst("<\\?xml[^?]*\\?>", "");
        String sbd = "<StandardBusinessDocument xmlns=\"http://www.unece.org/cefact/namespaces/StandardBusinessDocumentHeader\">"
                + "<StandardBusinessDocumentHeader><HeaderVersion>1.0</HeaderVersion></StandardBusinessDocumentHeader>"
                + ubl + "</StandardBusinessDocument>";

        var r = UblParser.racun(sbd.getBytes(StandardCharsets.UTF_8));

        assertEquals(UblParser.racun(Primjeri.eRacun(ime)), r);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "eRacun_PDV_NEOP_PP_trosak.xml, HR:PP, 100.00, 25.00, 3.00, 103.00, 128.00",
            "eRacun_PDV25_i_Neoporeziva_naknada_trosak.xml, HR:N, 100.00, 25.00, 10.00, 110.00, 135.00",
            "eRacun_PDV_NEOP_POVRATNA_NAKNADA_trosak.xml, HR:POVNAK, 100.00, 25.00, 5.00, 105.00, 130.00",
            "Racun_za_leasing_PDV_PPMV_aktivacija.xml, HR:PPMV, 10000.00, 2500.00, 2000.00, 12000.00, 14500.00"
    })
    void neoporeziviTrosakImaVlastituHrRasclambu(String ime, String oznaka, BigDecimal osnovica, BigDecimal pdv,
            BigDecimal trosak, BigDecimal bezPdv, BigDecimal zaPlacanje) {
        var r = UblParser.racun(Primjeri.eRacun(ime));

        var u = r.ukupanIznos();
        assertEquals(osnovica, u.neto());
        assertEquals(trosak, u.trosak());
        assertEquals(bezPdv, u.iznosBezPdv());
        assertEquals(pdv, u.pdv());
        assertEquals(zaPlacanje, u.iznosSPdv());
        assertEquals(zaPlacanje, u.iznosKojiDospijevaZaPlacanje());
        assertEquals(1, r.troskovi().size());
        assertEquals(trosak, r.troskovi().getFirst().iznosTrosak());
        assertEquals("E", r.troskovi().getFirst().kategorijaPdv());
        assertEquals(oznaka, r.troskovi().getFirst().hrOznakaPorezneKategorije());
        assertEquals(2, r.raspodjelaPdv().size());
        var hr = r.raspodjelaPdv().stream().filter(p -> oznaka.equals(p.hrOznakaKategorijaPdv())).findFirst().orElseThrow();
        var redovniPdv = r.raspodjelaPdv().stream().filter(p -> "HR:PDV25".equals(p.hrOznakaKategorijaPdv())).findFirst().orElseThrow();
        assertEquals("O", hr.kategorijaPdv());
        assertEquals(trosak, hr.oporeziviIznos());
        assertEquals(0, hr.iznosPoreza().signum());
        assertEquals("S", redovniPdv.kategorijaPdv());
        assertEquals(osnovica, redovniPdv.oporeziviIznos());
        assertEquals(pdv, redovniPdv.iznosPoreza());
    }

    @Test
    void povratnaNaknadaNaStavciImaIstiUkupniIznosKaoTrosak() {
        var r = UblParser.racun(Primjeri.eRacun("eRacun_PDV_NEOP_POVRATNA_NAKNADA_stavka.xml"));
        var trosak = UblParser.racun(Primjeri.eRacun("eRacun_PDV_NEOP_POVRATNA_NAKNADA_trosak.xml"));

        assertEquals(2, r.stavke().size());
        assertTrue(r.troskovi().isEmpty());
        assertEquals(new BigDecimal("105.00"), r.ukupanIznos().neto());
        assertEquals(trosak.ukupanIznos().pdv(), r.ukupanIznos().pdv());
        assertEquals(trosak.ukupanIznos().iznosKojiDospijevaZaPlacanje(), r.ukupanIznos().iznosKojiDospijevaZaPlacanje());
        var naknada = r.stavke().get(1);
        assertEquals("HR:POVNAK", naknada.artiklHrOznakaKategorijaPdv());
        assertEquals(new BigDecimal("5.00"), naknada.neto());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "HR"})
    void izdavateljIzvanPdvMozeKoristitiGln(String prefiks) {
        var xml = new String(Primjeri.eRacun("eRacun_Nije_u_sustavu_PDV.xml"), StandardCharsets.UTF_8)
                .replaceFirst("<cbc:CompanyID>", "<cbc:CompanyID>" + prefiks)
                .replaceFirst("9934\">" + Primjeri.OIB, "0088\">3855123456789");
        assertEquals(Primjeri.OIB, UblParser.racun(xml.getBytes(StandardCharsets.UTF_8)).izdavatelj().oibPorezniBroj());
    }

    @ParameterizedTest
    @ValueSource(strings = {"12345678901", "11111111119", ""})
    void endpointNePrikrivaNeispravanIliProturjecanBt32(String oib) {
        var xml = new String(Primjeri.eRacun("eRacun_Nije_u_sustavu_PDV.xml"), StandardCharsets.UTF_8)
                .replaceFirst("<cbc:CompanyID>[^<]+", "<cbc:CompanyID>" + oib).getBytes(StandardCharsets.UTF_8);
        assertTrue(assertThrows(UblException.class, () -> UblParser.racun(xml)).getMessage().contains("BT-32"));
        assertNull(UblParser.racun(xml, new ArrayList<>()).izdavatelj().oibPorezniBroj());
    }

    @Test
    void oibSeUzimaIzEndpointIdKadCompanyIdNemaHrPrefiks() {
        String xml = new String(Primjeri.eRacun("eRacun_PDV25.xml"), StandardCharsets.UTF_8)
                .replaceAll("<cbc:CompanyID>HR(\\d{11})</cbc:CompanyID>", "<cbc:CompanyID>$1</cbc:CompanyID>");

        var r = UblParser.racun(xml.getBytes(StandardCharsets.UTF_8));

        assertEquals(Primjeri.OIB, r.izdavatelj().oibPorezniBroj());
        assertEquals("11111111119", r.primatelj().oibPorezniBroj());
    }

    @Test
    void ukupniPdvSeCitaIzTaxTotalUValutiRacuna() {
        String xml = new String(Primjeri.eRacun("eRacun_PDV25.xml"), StandardCharsets.UTF_8)
                .replaceFirst("<cac:TaxTotal>", "<cac:TaxTotal><cbc:TaxAmount currencyID=\"USD\">999.99</cbc:TaxAmount></cac:TaxTotal><cac:TaxTotal>");
        var izvorni = UblParser.racun(Primjeri.eRacun("eRacun_PDV25.xml"));

        var r = UblParser.racun(xml.getBytes(StandardCharsets.UTF_8));

        assertEquals(izvorni.ukupanIznos().pdv(), r.ukupanIznos().pdv());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "<cbc:TaxAmount currencyID=\"EUR\">2.5E1</cbc:TaxAmount>",
            "<cbc:TaxAmount currencyID=\"USD\">999.99</cbc:TaxAmount>",
            "<cbc:TaxAmount currencyID=\"EUR\">999.99</cbc:TaxAmount><cbc:TaxAmount currencyID=\"EUR\">25.00</cbc:TaxAmount>"})
    void zahtijevaJedanUkupniPdvUValutiRacuna(String zamjena) {
        var xml = new String(Primjeri.eRacun("eRacun_PDV25.xml"), StandardCharsets.UTF_8)
                .replaceFirst("<cbc:TaxAmount[^>]*>[^<]*</cbc:TaxAmount>", zamjena).getBytes(StandardCharsets.UTF_8);
        var greske = new ArrayList<String>();

        assertThrows(UblException.class, () -> UblParser.racun(xml));
        assertNull(UblParser.racun(xml, greske).ukupanIznos().pdv());
        assertTrue(greske.stream().anyMatch(g -> g.contains("BT-110")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ID", "IssueDate", "InvoiceTypeCode", "ProfileID", "CompanyID", "EndpointID"})
    void dupliciranoPoljeNemaJednoznacnuVrijednost(String ime) {
        var original = new String(Primjeri.eRacun("eRacun_PDV25.xml"), StandardCharsets.UTF_8);
        var xml = original.replaceFirst("(<cbc:" + ime + "(?: [^>]*)?>[^<]+</cbc:" + ime + ">)", "$1$1");
        assertNotEquals(original, xml);
        var ulaz = xml.getBytes(StandardCharsets.UTF_8);
        assertThrows(UblException.class, () -> UblParser.racun(ulaz));
        var greske = new ArrayList<String>();
        var r = UblParser.racun(ulaz, greske);
        assertFalse(greske.isEmpty());
        assertNull(switch (ime) {
            case "ID" -> r.brojDokumenta();
            case "IssueDate" -> r.datumIzdavanja();
            case "InvoiceTypeCode" -> r.vrstaDokumenta();
            case "ProfileID" -> r.vrstaPoslovnogProcesa();
            default -> r.izdavatelj().oibPorezniBroj();
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"AccountingSupplierParty", "AccountingCustomerParty"})
    void neBiraPrvogOdViseSudionika(String grupa) {
        var original = new String(Primjeri.eRacun("eRacun_PDV25.xml"), StandardCharsets.UTF_8);
        var xml = original.replaceFirst("(?s)(<cac:" + grupa + ">.*?</cac:" + grupa + ">)", "$1$1")
                .getBytes(StandardCharsets.UTF_8);
        assertThrows(UblException.class, () -> UblParser.racun(xml));
        var r = UblParser.racun(xml, new ArrayList<>());
        if (grupa.equals("AccountingSupplierParty")) {
            assertNull(r.izdavatelj());
        } else {
            assertNull(r.primatelj());
        }
    }

    @Test
    void drugiBrojRacunaNeSmijeZamijenitiIzvorni() {
        var xml = new String(Primjeri.eRacun("eRacun_PDV25.xml"), StandardCharsets.UTF_8)
                .replaceFirst("<cbc:ID>", "<cbc:ID>OTHER</cbc:ID><cbc:ID>").getBytes(StandardCharsets.UTF_8);
        var e = assertThrows(UblException.class, () -> UblParser.racun(xml));
        assertTrue(e.greske().stream().anyMatch(g -> g.contains("BT-1 ")));
        assertNull(UblParser.racun(xml, new ArrayList<>()).brojDokumenta());
    }

    @Test
    void drugaValutaNeSmijeOdreditiUkupniPdv() {
        var xml = new String(Primjeri.eRacun("eRacun_PDV25.xml"), StandardCharsets.UTF_8)
                .replace("</cbc:DocumentCurrencyCode>", "</cbc:DocumentCurrencyCode><cbc:DocumentCurrencyCode>USD</cbc:DocumentCurrencyCode>")
                .replaceFirst("<cbc:TaxAmount[^>]+>25.00", "<cbc:TaxAmount currencyID=\"USD\">999.99")
                .getBytes(StandardCharsets.UTF_8);
        var greske = new ArrayList<String>();

        assertThrows(UblException.class, () -> UblParser.racun(xml));
        var r = UblParser.racun(xml, greske);
        assertNull(r.valuta());
        assertNull(r.ukupanIznos().pdv());
        assertTrue(greske.stream().anyMatch(g -> g.contains("BT-5 ")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"<cbc:PayableAmount currencyID=\"USD\">900.00", "<cbc:PayableAmount>125.00",
            "<cbc:PayableAmount currencyID=\"EUR\">1.25E2"})
    void neispravanIznosZaPlacanje(String vrijednost) {
        var xml = new String(Primjeri.eRacun("eRacun_PDV25.xml"), StandardCharsets.UTF_8)
                .replaceFirst("<cbc:PayableAmount[^>]*>[^<]+", vrijednost).getBytes(StandardCharsets.UTF_8);

        assertTrue(assertThrows(UblException.class, () -> UblParser.racun(xml)).getMessage().contains("BT-115"));
        assertNull(UblParser.racun(xml, new ArrayList<>()).ukupanIznos().iznosKojiDospijevaZaPlacanje());
    }

    @Test
    void endpointNePrikrivaNeispravanOibIzdavatelja() {
        var xml = new String(Primjeri.eRacun("eRacun_PDV25.xml"), StandardCharsets.UTF_8)
                .replace("HR" + Primjeri.OIB, "HR12345678901").getBytes(StandardCharsets.UTF_8);

        assertTrue(assertThrows(UblException.class, () -> UblParser.racun(xml)).getMessage().contains("BT-31"));
        assertNull(UblParser.racun(xml, new ArrayList<>()).izdavatelj().oibPorezniBroj());
    }

    @Test
    void uzimajuSeSamoKpdKlasifikacije() {
        String xml = new String(Primjeri.eRacun("eRacun_PDV25.xml"), StandardCharsets.UTF_8)
                .replaceFirst("<cac:CommodityClassification>", "<cac:CommodityClassification><cbc:ItemClassificationCode listID=\"STI\">43211503</cbc:ItemClassificationCode></cac:CommodityClassification><cac:CommodityClassification>");

        var r = UblParser.racun(xml.getBytes(StandardCharsets.UTF_8));

        assertTrue(r.stavke().stream().flatMap(st -> st.klasifikacije().stream()).allMatch(k -> "CG".equals(k.identifikatorSheme())));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "<cbc:ChargeIndicator/>", "<cbc:ChargeIndicator>yes</cbc:ChargeIndicator>",
            "<cbc:ChargeIndicator><cbc:ID>true</cbc:ID></cbc:ChargeIndicator>",
            "<cbc:ChargeIndicator>true</cbc:ChargeIndicator><cbc:ChargeIndicator>false</cbc:ChargeIndicator>"})
    void nejasanIndikatorNeSmijePromijenitiTrosakUPopust(String indikator) {
        var xml = new String(Primjeri.eRacun("eRacun_PDV25_i_Neoporeziva_naknada_trosak.xml"), StandardCharsets.UTF_8)
                .replace("<cbc:ChargeIndicator>true</cbc:ChargeIndicator>", indikator).getBytes(StandardCharsets.UTF_8);

        assertThrows(UblException.class, () -> UblParser.racun(xml));
        var greske = new ArrayList<String>();
        var r = UblParser.racun(xml, greske);
        assertTrue(greske.stream().anyMatch(g -> g.contains("ChargeIndicator")));
        assertTrue(r.popusti().isEmpty() && r.troskovi().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "false"})
    void indikatorPopusta(String vrijednost) {
        var xml = new String(Primjeri.eRacun("eRacun_PDV25_i_Neoporeziva_naknada_trosak.xml"), StandardCharsets.UTF_8)
                .replace(">true</cbc:ChargeIndicator>", ">" + vrijednost + "</cbc:ChargeIndicator>");
        var r = UblParser.racun(xml.getBytes(StandardCharsets.UTF_8));
        assertEquals(1, r.popusti().size());
        assertTrue(r.troskovi().isEmpty());
    }

    @Test
    void neispravanIndikatorKopijeNijeFalse() {
        var xml = new String(Primjeri.eRacun("eRacun_PDV25.xml"), StandardCharsets.UTF_8)
                .replaceFirst("<cbc:ID>", "<cbc:CopyIndicator>yes</cbc:CopyIndicator><cbc:ID>");
        assertThrows(UblException.class, () -> UblParser.racun(xml.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void chargeIndicatorPrihvacaJedinicuINulu() {
        var izvorni = UblParser.racun(Primjeri.eRacun("eRacun_PDV25_i_Neoporeziva_naknada_trosak.xml"));
        String xml = new String(Primjeri.eRacun("eRacun_PDV25_i_Neoporeziva_naknada_trosak.xml"), StandardCharsets.UTF_8)
                .replace("<cbc:ChargeIndicator>true</cbc:ChargeIndicator>", "<cbc:ChargeIndicator>1</cbc:ChargeIndicator>")
                .replace("<cbc:ChargeIndicator>false</cbc:ChargeIndicator>", "<cbc:ChargeIndicator>0</cbc:ChargeIndicator>");

        var r = UblParser.racun(xml.getBytes(StandardCharsets.UTF_8));

        assertFalse(izvorni.troskovi().isEmpty() && izvorni.popusti().isEmpty());
        assertEquals(izvorni.troskovi(), r.troskovi());
        assertEquals(izvorni.popusti(), r.popusti());
    }

    @Test
    void razlogOslobodenjaIzStandardneRasclambeKadGaHrProsirenjeNema() {
        String xml = new String(Primjeri.eRacun("eRacun_Oslobodjeno_PDV.xml"), StandardCharsets.UTF_8)
                .replaceFirst("(<cac:TaxCategory>\\s*<cbc:ID>E</cbc:ID>\\s*<cbc:Percent>0</cbc:Percent>)",
                        "$1<cbc:TaxExemptionReasonCode>VATEX-EU-132</cbc:TaxExemptionReasonCode>");

        var r = UblParser.racun(xml.getBytes(StandardCharsets.UTF_8));

        assertEquals("HR:E", r.raspodjelaPdv().get(0).hrOznakaKategorijaPdv());
        assertEquals("VATEX-EU-132", r.raspodjelaPdv().get(0).razlogOslobodenja());
    }

    @Test
    void strogoCitanjeJavljaSveGreskeOdjednom() {
        String xml = new String(Primjeri.eRacun("eRacun_PDV25.xml"), StandardCharsets.UTF_8)
                .replace("<cbc:ProfileID>P1</cbc:ProfileID>", "")
                .replaceFirst("<cbc:ID>1-P1-1</cbc:ID>", "");

        var e = assertThrows(UblException.class, () -> UblParser.racun(xml.getBytes(StandardCharsets.UTF_8)));

        assertEquals(2, e.greske().size(), e.greske().toString());
        assertTrue(e.greske().stream().anyMatch(g -> g.startsWith("Nedostaje BT-1 ")));
        assertTrue(e.greske().stream().anyMatch(g -> g.startsWith("Nedostaje BT-23 ")));
    }

    @Test
    void tolerantnoCitanjeVracaDjelomicanRacun() {
        String xml = new String(Primjeri.eRacun("eRacun_PDV25.xml"), StandardCharsets.UTF_8)
                .replace("<cbc:ProfileID>P1</cbc:ProfileID>", "");
        var greske = new ArrayList<String>();

        var r = UblParser.racun(xml.getBytes(StandardCharsets.UTF_8), greske);

        assertEquals(1, greske.size(), greske.toString());
        assertNull(r.vrstaPoslovnogProcesa());
        assertEquals("1-P1-1", r.brojDokumenta());
    }

    @Test
    void dokumentBezRacunaJeGreska() {
        var e = assertThrows(UblException.class, () -> UblParser.racun("<a/>".getBytes(StandardCharsets.UTF_8)));

        assertTrue(e.getMessage().contains("Invoice"));
    }

    @Test
    void doctypeSeOdbija() {
        String xxe = "<?xml version=\"1.0\"?><!DOCTYPE a [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><a>&x;</a>";

        assertThrows(UblException.class, () -> UblParser.racun(xxe.getBytes(StandardCharsets.UTF_8)));
    }
}

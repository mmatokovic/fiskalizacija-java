package io.github.mmatokovic.fiskalizacija.b2c;

import io.github.mmatokovic.fiskalizacija.FiskalizacijaException;
import io.github.mmatokovic.fiskalizacija.NeispravanZahtjevException;
import io.github.mmatokovic.fiskalizacija.Okruzenje;
import io.github.mmatokovic.fiskalizacija.PotpisOdgovora;
import io.github.mmatokovic.fiskalizacija.Potpisivac;
import io.github.mmatokovic.fiskalizacija.Primjeri;
import io.github.mmatokovic.fiskalizacija.internal.b2c.B2cZahtjevi;
import io.github.mmatokovic.fiskalizacija.internal.potpis.ProvjeraPotpisa;
import io.github.mmatokovic.fiskalizacija.internal.potpis.XmlDsig;
import io.github.mmatokovic.fiskalizacija.internal.xml.Xml;
import io.github.mmatokovic.fiskalizacija.internal.xml.Xsd;
import mockwebserver3.Dispatcher;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.URI;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class B2cClientTest {

    private static final String JIR = "6b7749c6-56c1-4cf5-b7f7-9f29cebc9f7f";
    private static final String SOAP_ACTION = "http://e-porezna.porezna-uprava.hr/fiskalizacija/2012/services/FiskalizacijaService/";

    private final Potpisivac potpisivac = Primjeri.potpisivac();
    private final List<RecordedRequest> primljeno = new CopyOnWriteArrayList<>();
    private MockWebServer server;
    private volatile int status = 200;
    private volatile String odgovor;
    private volatile boolean potpisati = true;
    private volatile String idPoruke;

    @BeforeEach
    void pokreni() throws IOException {
        odgovor = Primjeri.tekst("/primjeri/b2c/RacunOdgovor.xml");
        server = new MockWebServer();
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest r) {
                primljeno.add(r);
                String zahtjev = r.getBody() == null ? "" : r.getBody().utf8();
                var id = Pattern.compile("<tns:IdPoruke>([^<]+)</tns:IdPoruke>").matcher(zahtjev);
                String o = odgovor.replace("ID_PORUKE", idPoruke != null ? idPoruke : id.find() ? id.group(1) : "");
                return new MockResponse.Builder().code(status).body(potpisati ? potpisi(o) : o).build();
            }
        });
        server.start(InetAddress.getLoopbackAddress(), 0);
    }

    @AfterEach
    void zaustavi() {
        server.close();
    }

    @Test
    void racunIzSluzbenogPrimjeraSeSaljeIstiIDobivaJir() throws Exception {
        var rezultat = client().racun(sluzbeniPrimjer());

        assertThat(rezultat.prihvacen()).isTrue();
        assertThat(rezultat.jir()).isEqualTo(JIR);
        assertThat(QrKod.poveznica(rezultat, sluzbeniPrimjer())).contains("?jir=" + JIR + "&");
        assertThat(rezultat.potpisOdgovora()).isEqualTo(PotpisOdgovora.ISPRAVAN);
        var ocekivano = Xml.parsiraj(Primjeri.tekst("/primjeri/b2c/RacunZahtjev.xml")).getDocumentElement();
        assertThat(jednako(element(poslano(), "Racun"), element(ocekivano, "Racun"))).as(rezultat.soapZahtjev()).isTrue();
        assertThat(primljeno.get(0).getHeaders().get("SOAPAction")).isEqualTo("\"" + SOAP_ACTION + "racuni\"");
        assertThat(primljeno.get(0).getHeaders().get("Content-Type")).startsWith("text/xml");
    }

    @Test
    void zahtjevJePotpisanPremaSpecifikacijiIProlaziShemu() throws Exception {
        var rezultat = client().racun(sluzbeniPrimjer());

        var zahtjev = element(Xml.parsiraj(rezultat.soapZahtjev()).getDocumentElement(), "RacunZahtjev");
        assertThat(Xsd.greske(zahtjev)).isEmpty();
        assertThat(ProvjeraPotpisa.provjeri(zahtjev, Primjeri.sidra(potpisivac), List.of())).isEqualTo(PotpisOdgovora.ISPRAVAN);
        assertThat(rezultat.soapZahtjev())
                .contains("Algorithm=\"http://www.w3.org/2001/10/xml-exc-c14n#\"")
                .contains("Algorithm=\"http://www.w3.org/2001/04/xmldsig-more#rsa-sha256\"")
                .contains("Algorithm=\"http://www.w3.org/2001/04/xmlenc#sha256\"")
                .contains("X509IssuerSerial");
    }

    @Test
    void racunBezZkiDobivaIzracunatiZki() {
        var racun = osnovniRacun().build();

        var rezultat = client().racun(racun);

        assertThat(rezultat.zastKod()).isEqualTo(Zki.izracunaj(potpisivac, racun));
        assertThat(rezultat.soapZahtjev()).contains("<tns:ZastKod>" + rezultat.zastKod() + "</tns:ZastKod>");
    }

    @Test
    void racunZahtijevaJedanIspravanJir() {
        var xml = odgovor;
        try (var c = client()) {
            for (var jir : List.of("", "x", JIR + "</tns:Jir><tns:Jir>" + JIR)) {
                odgovor = xml.replace(JIR, jir);
                assertThatThrownBy(() -> c.racun(osnovniRacun().build())).isInstanceOf(FiskalizacijaException.class);
            }
            odgovor = xml.replace("tns:Jir", "Jir");
            assertThatThrownBy(() -> c.racun(osnovniRacun().build())).isInstanceOf(FiskalizacijaException.class);
            odgovor = xml.replace("</soap:Body>", "<soap:Fault/></soap:Body>");
            assertThatThrownBy(() -> c.racun(osnovniRacun().build())).isInstanceOf(FiskalizacijaException.class);
        }
    }

    private String provjeraOdgovor(String sifra) {
        return provjeraOdgovor(osnovniRacun().build(), sifra);
    }

    private String provjeraOdgovor(Racun racun, String sifra) {
        var zki = racun.zastKod() == null ? Zki.izracunaj(potpisivac, racun) : racun.zastKod();
        var z = B2cZahtjevi.provjera(racun, zki, Primjeri.SAT);
        return Xml.serijaliziraj(z.dokument()).replace(z.idPoruke(), "ID_PORUKE")
                .replace("ProvjeraZahtjev", "ProvjeraOdgovor")
                .replace("</tns:Racun>", "</tns:Racun><tns:Greske>" + zapis(sifra) + "</tns:Greske>");
    }

    private static String zapis(String sifra) {
        return "<tns:Greska><tns:SifraGreske>" + sifra + "</tns:SifraGreske>"
                + "<tns:PorukaGreske>Rezultat provjere</tns:PorukaGreske></tns:Greska>";
    }

    @Test
    void servisnaGreskaBezRacunaIProstoraZadrzavaPotpisIStatus() {
        status = 500;
        odgovor = Primjeri.tekst("/primjeri/b2c/ProvjeraOdgovorS002.xml");
        try (var c = client()) {
            var r = c.provjeriRacun(osnovniRacun().build());
            assertThat(r.ishod()).isEqualTo(RezultatProvjere.Ishod.GRESKE);
            assertThat(r.greske()).extracting(Greska::sifra).containsExactly("s002");
            assertThat(r.odgovor().httpStatus()).isEqualTo(500);
            assertThat(r.odgovor().prihvacen()).isFalse();
            assertThat(r.odgovor().soapOdgovor()).contains("s002", "Signature");

            potpisati = false;
            var nepotvrden = c.provjeriRacun(osnovniRacun().build());
            assertThat(nepotvrden.ishod()).isEqualTo(RezultatProvjere.Ishod.NEPOTVRDEN);
            assertThatThrownBy(nepotvrden::greske).isInstanceOf(IllegalStateException.class);

            potpisati = true;
            odgovor = odgovor.replace("ProvjeraOdgovor", "DohvatiRadnoVrijemeOdgovor");
            var rv = c.dohvatiRadnoVrijeme("12345678901", "POS001", VrstaRadnogVremena.SVE, "10987654321");
            assertThat(rv.potpisOdgovora()).isEqualTo(PotpisOdgovora.ISPRAVAN);
            assertThat(rv.httpStatus()).isEqualTo(500);
            assertThat(rv.greske()).extracting(Greska::sifra).containsExactly("s002");
            assertThat(rv.radnoVrijeme()).isNull();
            assertThat(rv.prihvacen()).isFalse();
            assertThat(rv.prihvacenBezProvjerePotpisa()).isFalse();
        }
    }

    @Test
    void bezPoslovnogSadrzajaDopusteneSuSamoServisneGreske() {
        status = 500;
        var xml = Primjeri.tekst("/primjeri/b2c/ProvjeraOdgovorS002.xml");
        try (var c = client()) {
            for (var o : List.of(xml.replace("s002", "v100"), xml.replace("s002", "v101"),
                    xml.replace("</tns:Greske>", zapis("v100") + "</tns:Greske>"),
                    xml.replace("tns:SifraGreske", "SifraGreske"),
                    xml.replace("s002", "s002</tns:SifraGreske><tns:SifraGreske>s003"),
                    xml.replace("ID_PORUKE", "drugi-id"), xml.replace("<tns:Greske>", "<tns:Jir/><tns:Greske>"))) {
                odgovor = o;
                assertThatThrownBy(() -> c.provjeriRacun(osnovniRacun().build())).isInstanceOf(FiskalizacijaException.class);
                odgovor = o.replace("ProvjeraOdgovor", "DohvatiRadnoVrijemeOdgovor");
                assertThatThrownBy(() -> c.dohvatiRadnoVrijeme("12345678901", "POS001", VrstaRadnogVremena.SVE, "10987654321"))
                        .isInstanceOf(FiskalizacijaException.class);
            }
        }
    }

    @Test
    void provjeraTraziPotpisIV100() {
        odgovor = provjeraOdgovor("v100");
        try (var c = client()) {
            var r = c.provjera(osnovniRacun().build());
            assertThat(r.provjeraIspravna()).isTrue();
            assertThat(r.prihvacen()).isFalse();
            potpisati = false;
            assertThat(c.provjera(osnovniRacun().build()).provjeraIspravna()).isFalse();
        }
    }

    @Test
    void provjeraOdvajaPotvrduOdGresakaIPotpisa() {
        var xml = provjeraOdgovor("s001");
        var racun = osnovniRacun().build();
        try (var c = client()) {
            odgovor = xml.replace("s001", "v100");
            var r = c.provjeriRacun(racun);
            assertThat(r.ishod()).isEqualTo(RezultatProvjere.Ishod.ISPRAVAN);
            assertThat(r.greske()).isEmpty();
            assertThat(r.odgovor().greske()).extracting(Greska::sifra).containsExactly("v100");
            assertThat(r.odgovor().prihvacen()).isFalse();
            assertThat(primljeno).hasSize(1);

            potpisati = false;
            var nepotvrden = c.provjeriRacun(racun);
            assertThat(nepotvrden.ishod()).isEqualTo(RezultatProvjere.Ishod.NEPOTVRDEN);
            assertThatThrownBy(nepotvrden::greske).isInstanceOf(IllegalStateException.class);

            potpisati = true;
            for (var greske : List.of(xml, xml.replace("</tns:Greske>",
                    zapis("v100") + "</tns:Greske>"))) {
                odgovor = greske;
                var neispravan = c.provjeriRacun(racun);
                assertThat(neispravan.ishod()).isEqualTo(RezultatProvjere.Ishod.GRESKE);
                assertThat(neispravan.greske()).extracting(Greska::sifra).containsExactly("s001");
            }
        }
    }

    @Test
    void provjeraUsporedujeCijeliRacun() {
        var racun = sluzbeniPrimjer();
        var xml = provjeraOdgovor(racun, "v100");
        try (var c = client()) {
            odgovor = xml.replace(">true<", ">1<").replace(">false<", ">0<").replace(">10.00<", ">+010.00<");
            assertThat(odgovor).isNotEqualTo(xml);
            assertThat(c.provjeriRacun(racun).ishod()).isEqualTo(RezultatProvjere.Ishod.ISPRAVAN);
            for (var polje : List.of("USustPdv", "NakDost", "Stopa", "Osnovica", "Iznos", "IznosN", "NazivN",
                    "IznosOslobPdv", "IznosMarza", "IznosNePodlOpor", "ParagonBrRac", "SpecNamj")) {
                odgovor = xml.replaceFirst("<tns:" + polje + ">[^<]+", "<tns:" + polje + ">0.00");
                assertThat(odgovor).isNotEqualTo(xml);
                assertThatThrownBy(() -> c.provjeriRacun(racun)).isInstanceOf(FiskalizacijaException.class);
            }
        }
    }

    @Test
    void provjeraTraziIstiOibPrimatelja() {
        var racun = osnovniRacun().oibPrimateljaRacuna("11111111119").build();
        try (var c = client()) {
            odgovor = provjeraOdgovor("v100");
            assertThatThrownBy(() -> c.provjeriRacun(racun)).isInstanceOf(FiskalizacijaException.class);
            odgovor = provjeraOdgovor(racun, "v100");
            assertThatThrownBy(() -> c.provjeriRacun(osnovniRacun().build())).isInstanceOf(FiskalizacijaException.class);
            odgovor = odgovor.replace("11111111119", "12345678903");
            assertThatThrownBy(() -> c.provjeriRacun(racun)).isInstanceOf(FiskalizacijaException.class);
        }
    }

    @Test
    void nejasnaProvjeraNijePozitivanRezultat() {
        var xml = provjeraOdgovor("v100");
        try (var c = client()) {
            for (var neispravan : List.of(
                    xml.replaceFirst("(?s)<tns:Racun>.*?</tns:Racun>", ""),
                    xml.replace("<tns:USustPdv>true<", "<tns:USustPdv>false<"),
                    xml.replace("<tns:NakDost>false<", "<tns:NakDost>true<"),
                    xml.replace("<tns:Stopa>25.00<", "<tns:Stopa>0025.00<"),
                    xml.replace("<tns:Iznos>2.50<", "<tns:Iznos>2.51<"),
                    xml.replaceFirst("(?s)<tns:Pdv>.*?</tns:Pdv>", ""),
                    xml.replace("<tns:NacinPlac>G</tns:NacinPlac>", ""),
                    xml.replace("<tns:OibOper>12345678903<", "<tns:OibOper>11111111119<"),
                    xml.replaceFirst("<tns:OznSlijed>.*?</tns:OznSlijed>", ""),
                    xml.replace("<tns:NacinPlac>G<", "<tns:NacinPlac>K<"),
                    xml.replace("</tns:NacinPlac>", "</tns:NacinPlac><tns:NacinPlac>G</tns:NacinPlac>"),
                    xml.replace(">G</tns:NacinPlac>", "><tns:Kod>G</tns:Kod></tns:NacinPlac>"),
                    xml.replace("<tns:BrOznRac>1<", "<tns:BrOznRac>999<"),
                    xml.replace("<tns:IznosUkupno>12.50<", "<tns:IznosUkupno>99.50<"),
                    xml.replace("</tns:Oib>", "</tns:Oib><tns:Oib>12345678903</tns:Oib>"),
                    xml.replace("ID_PORUKE", ""),
                    xml.replace("v100", ""), xml.replace("v100", "v10"),
                    xml.replace("tns:SifraGreske", "SifraGreske"),
                    xml.replace("tns:Greska", "Greska"),
                    xml.replace("v100", "v100</tns:SifraGreske><tns:SifraGreske>s001"),
                    xml.replace(zapis("v100"), zapis("v100").repeat(2)))) {
                assertThat(neispravan).isNotEqualTo(xml);
                odgovor = neispravan;
                assertThatThrownBy(() -> c.provjeriRacun(osnovniRacun().build()))
                        .isInstanceOfSatisfying(FiskalizacijaException.class, e -> {
                            assertThat(e.httpStatus()).isEqualTo(200);
                            assertThat(e.soapOdgovor()).contains("Signature");
                        });
            }
        }
    }

    @Test
    void dohvatOdbijaDrugiProstorOibINemogucDatum() {
        var xml = Primjeri.tekst("/primjeri/b2c/DohvatiRadnoVrijemeOdgovor.xml");
        try (var c = client()) {
            for (var neispravan : List.of(xml.replace("POS001", "POS999"), xml.replace("12345678901", "10987654321"),
                    xml.replace("<fis:OznPosPr>POS001</fis:OznPosPr>", ""),
                    xml.replace("fis:Oib", "Oib"), xml.replace(">08.12.2025<", ">31.02.2026<"))) {
                assertThat(neispravan).isNotEqualTo(xml);
                odgovor = neispravan;
                assertThatThrownBy(() -> c.dohvatiRadnoVrijeme("12345678901", "POS001", VrstaRadnogVremena.SVE, "10987654321"))
                        .isInstanceOf(FiskalizacijaException.class);
            }
            odgovor = xml.replace(">08.12.2025<", ">29.02.2028<");
            var r = c.dohvatiRadnoVrijeme("12345678901", "POS001", VrstaRadnogVremena.SVE, "10987654321");
            assertThat(r.prihvacen()).isTrue();
            assertThat(r.radnoVrijeme().redovno().getFirst().datumOd()).isEqualTo(LocalDate.of(2028, 2, 29));
        }
    }

    @Test
    void produkcijaZahtijevaHttpsINeDopustaProvjeru() {
        var builder = B2cClient.builder(Okruzenje.PRODUKCIJA, potpisivac);
        assertThatThrownBy(() -> builder.adresa(adresa())).isInstanceOf(IllegalArgumentException.class);
        try (var c = builder.build()) {
            assertThatThrownBy(() -> c.provjera(osnovniRacun().build())).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void paralelniPoziviIWebKlijentNakonZatvaranja() throws Exception {
        var c = client();
        try (c; var pool = java.util.concurrent.Executors.newFixedThreadPool(4)) {
            var pozivi = java.util.stream.IntStream.range(0, 8)
                    .mapToObj(i -> pool.submit(() -> c.racun(osnovniRacun().build()))).toList();
            var rezultati = new ArrayList<Rezultat>();
            for (var poziv : pozivi) {
                rezultati.add(poziv.get());
            }
            assertThat(rezultati).allMatch(Rezultat::prihvacen).extracting(Rezultat::idPoruke).doesNotHaveDuplicates();
        }
        c.close();
        assertThatThrownBy(() -> c.racun(osnovniRacun().build())).isInstanceOf(FiskalizacijaException.class);
        assertThat(primljeno).hasSize(8);
    }

    @Test
    void ispisRacunaIPorukaNeSadrziOib() {
        assertThat(osnovniRacun().build().toString()).doesNotContain(Primjeri.OIB);
        assertThat(new Greska("s001", Primjeri.OIB).toString()).doesNotContain(Primjeri.OIB);
        assertThat(new PorukaOdgovora("p003", Primjeri.OIB).toString()).doesNotContain(Primjeri.OIB);
    }

    @Test
    void greskaIzSluzbenogPrimjeraNijeIznimka() {
        odgovor = Primjeri.tekst("/primjeri/b2c/RacunOdgovorGreska.xml");

        var rezultat = client().racun(osnovniRacun().build());

        assertThat(rezultat.prihvacenBezProvjerePotpisa()).isFalse();
        assertThat(rezultat.jir()).isNull();
        assertThat(rezultat.zastKod()).isNotNull();
        assertThat(rezultat.greske()).singleElement().satisfies(g -> assertThat(g.sifra()).isEqualTo("s001"));
    }

    @Test
    void greskaBezIdPorukeSePrihvaca() {
        odgovor = Primjeri.tekst("/primjeri/b2c/RacunOdgovorGreska.xml");
        idPoruke = "";

        assertThat(client().racun(osnovniRacun().build()).greske()).hasSize(1);
    }

    @Test
    void odgovorZaDruguPorukuJeIznimka() {
        idPoruke = "733362f1-063f-11e2-892e-0800200c9a66";

        assertThatThrownBy(() -> client().racun(osnovniRacun().build()))
                .isInstanceOf(FiskalizacijaException.class)
                .hasMessageContaining("733362f1");
    }

    @Test
    void nepotpisanOdgovorNijePrihvacen() {
        potpisati = false;

        var rezultat = client().racun(osnovniRacun().build());

        assertThat(rezultat.potpisOdgovora()).isEqualTo(PotpisOdgovora.NEDOSTAJE);
        assertThat(rezultat.prihvacenBezProvjerePotpisa()).isTrue();
        assertThat(QrKod.poveznica(rezultat, osnovniRacun().build())).contains("?zki=" + rezultat.zastKod() + "&");
        assertThat(rezultat.prihvacen()).isFalse();
    }

    @Test
    void zadanoSeTestniCertifikatNePrihvacaKaoPotpisnik() {
        var client = B2cClient.builder(Okruzenje.TEST, potpisivac)
                .adresa(adresa())
                .povjerljiviCertifikati(Primjeri.sidra(potpisivac), List.of())
                .build();

        assertThat(client.racun(osnovniRacun().build()).potpisOdgovora()).isEqualTo(PotpisOdgovora.NEPOUZDAN_CERTIFIKAT);
    }

    @Test
    void iznosSViseOdDvijeDecimaleSeNeSalje() {
        var racun = osnovniRacun().pdv(List.of(new Porez(new BigDecimal("25.00"), new BigDecimal("8.001"), new BigDecimal("2.00"))))
                .build();

        assertThatThrownBy(() -> client().racun(racun)).isInstanceOf(NeispravanZahtjevException.class);
        assertThat(primljeno).isEmpty();
    }

    @Test
    void racunKojiNeProlaziShemuSeNeSalje() {
        var racun = Racun.builder("12345678903", LocalDateTime.of(2026, 3, 2, 10, 30, 15), new BrojRacuna("A1", "POSL1", "1"),
                new BigDecimal("10.00"), NacinPlacanja.G, "12345678903").build();

        assertThatThrownBy(() -> client().racun(racun))
                .isInstanceOf(NeispravanZahtjevException.class)
                .hasMessageContaining("BrOznRac");
        assertThat(primljeno).isEmpty();
    }

    @Test
    void soapFaultJeIznimka() {
        potpisati = false;
        odgovor = "<soap:Envelope xmlns:soap=\"http://schemas.xmlsoap.org/soap/envelope/\"><soap:Body><soap:Fault>"
                + "<faultcode>soap:Server</faultcode><faultstring>Interna greska</faultstring></soap:Fault></soap:Body></soap:Envelope>";

        assertThatThrownBy(() -> client().racun(osnovniRacun().build()))
                .isInstanceOf(FiskalizacijaException.class)
                .hasMessageContaining("Interna greska");
    }

    @Test
    void adresaBezShemeIliHostaNijeDopustena() {
        var builder = B2cClient.builder(Okruzenje.TEST, potpisivac);
        for (var adresa : List.of("gateway.example/fiskalizacija", "ftp://gateway.example/", "https:///fiskalizacija")) {
            assertThatThrownBy(() -> builder.adresa(URI.create(adresa)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining(adresa);
        }
    }

    @Test
    void zatvorenKlijentNeSalje() {
        assumeTrue(Runtime.version().feature() >= 21, "HttpClient je AutoCloseable od JDK 21");
        var client = client();
        client.close();

        assertThatThrownBy(() -> client.echo("proba")).isInstanceOf(FiskalizacijaException.class);
        assertThat(primljeno).isEmpty();
    }

    @Test
    void echoVracaTekstOdgovora() {
        potpisati = false;
        odgovor = "<soap:Envelope xmlns:soap=\"http://schemas.xmlsoap.org/soap/envelope/\"><soap:Body>"
                + "<tns:EchoResponse xmlns:tns=\"http://www.apis-it.hr/fin/2012/types/f73\">proba</tns:EchoResponse></soap:Body></soap:Envelope>";

        assertThat(client().echo("proba")).isEqualTo("proba");
        assertThat(primljeno.get(0).getBody().utf8()).contains("EchoRequest").doesNotContain("Signature");
    }

    @Test
    void transakcijskoPlacanjeNeDopustaOibPrimatelja() {
        var oib = "11111111119";
        assertThatThrownBy(() -> osnovniRacun(NacinPlacanja.T).oibPrimateljaRacuna(oib).build())
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("181");
        var racun = osnovniRacun().oibPrimateljaRacuna(oib).build();
        try (var c = client()) {
            assertThatThrownBy(() -> c.promijeniPodatkeRacuna(racun, NacinPlacanja.T, oib))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("181");
            assertThatThrownBy(() -> c.promijeniNacPlac(racun, NacinPlacanja.T))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("181");
            assertThat(primljeno).isEmpty();
            odgovor = Primjeri.tekst("/primjeri/b2c/PromijeniPodatkeRacunaOdgovor.xml");
            assertThat(c.promijeniPodatkeRacuna(racun, NacinPlacanja.T, null).prihvacen()).isTrue();
        }
    }

    @Test
    void promjenaPodatakaSaljeOboPodatkaIPrazanOibZaBrisanje() throws Exception {
        odgovor = Primjeri.tekst("/primjeri/b2c/PromijeniPodatkeRacunaOdgovor.xml");
        var racun = osnovniRacun().oibPrimateljaRacuna("11111111119").build();

        var rezultat = client().promijeniPodatkeRacuna(racun, NacinPlacanja.K, null);

        assertThat(rezultat.prihvacen()).isTrue();
        assertThat(rezultat.poruka().sifraPoruke()).isEqualTo("p005");
        var poslanRacun = element(poslano(), "Racun");
        assertThat(tekst(poslanRacun, "NacinPlac")).isEqualTo("G");
        assertThat(tekst(poslanRacun, "OibPrimateljaRacuna")).isEqualTo("11111111119");
        assertThat(tekst(poslanRacun, "PromijenjeniNacinPlac")).isEqualTo("K");
        assertThat(tekst(poslanRacun, "PromijenjeniOibPrimateljaRacuna")).isEmpty();
        assertThat(primljeno.get(0).getHeaders().get("SOAPAction")).isEqualTo("\"" + SOAP_ACTION + "promijeniPodatkeRacuna\"");
    }

    @Test
    void promjenaNacinaPlacanja() throws Exception {
        odgovor = Primjeri.tekst("/primjeri/b2c/PromijeniNacPlacOdgovor.xml");

        var rezultat = client().promijeniNacPlac(osnovniRacun().build(), NacinPlacanja.T);

        assertThat(rezultat.prihvacen()).isTrue();
        assertThat(tekst(element(poslano(), "Racun"), "PromijenjeniNacinPlac")).isEqualTo("T");
    }

    @Test
    void napojnicaSeSaljeUzPodatkeRacuna() throws Exception {
        odgovor = Primjeri.tekst("/primjeri/b2c/NapojnicaOdgovor.xml");

        var rezultat = client().napojnica(osnovniRacun().build(), new Napojnica(new BigDecimal("2"), NacinPlacanja.K));

        assertThat(rezultat.prihvacen()).isTrue();
        assertThat(rezultat.poruka().sifraPoruke()).isEqualTo("p002");
        var napojnica = element(element(poslano(), "Racun"), "Napojnica");
        assertThat(tekst(napojnica, "iznosNapojnice")).isEqualTo("2.00");
        assertThat(tekst(napojnica, "nacinPlacanjaNapojnice")).isEqualTo("K");
    }

    @Test
    void prijavaRadnogVremenaIzSluzbenogPrimjera() throws Exception {
        odgovor = Primjeri.tekst("/primjeri/b2c/PrijaviRadnoVrijemeOdgovor.xml");
        var radnoVrijeme = new RadnoVrijeme(
                List.of(Redovno.jednokratno(LocalDate.of(2025, 6, 24), null, "Standardno radno vrijeme",
                        List.of(new Jednokratno(1, "08:00", "16:00")))),
                List.of(Iznimka.jednokratno(LocalDate.of(2025, 12, 25), "10:00", "14:00")));

        var rezultat = client().prijaviRadnoVrijeme("12345678901", "POS001", radnoVrijeme, "10987654321");

        assertThat(rezultat.prihvacen()).isTrue();
        var primjer = Xml.parsiraj(Primjeri.tekst("/primjeri/b2c/PrijaviRadnoVrijemeZahtjev.xml")).getDocumentElement();
        var prostor = element(primjer, "PoslovniProstor");
        prostor.removeChild(element(prostor, "OibOper"));
        var zahtjev = element(poslano(), "PrijaviRadnoVrijemeZahtjev");
        assertThat(jednako(element(zahtjev, "PoslovniProstor"), prostor)).as(rezultat.soapZahtjev()).isTrue();
        assertThat(tekst(zahtjev, "OibOper")).isEqualTo("10987654321");
        assertThat(primljeno.get(0).getHeaders().get("SOAPAction")).isEqualTo("\"" + SOAP_ACTION + "promijeniPodatkeRacuna\"");
    }

    @Test
    void dvokratnaIznimkaIRedovnoPoDogovoruProlazeShemu() {
        odgovor = Primjeri.tekst("/primjeri/b2c/PrijaviRadnoVrijemeOdgovor.xml");
        var radnoVrijeme = new RadnoVrijeme(
                List.of(Redovno.poDogovoru(LocalDate.of(2026, 3, 5), null, null),
                        Redovno.dvokratno(LocalDate.of(2026, 3, 10), LocalDate.of(2026, 3, 31), null,
                                List.of(new Dvokratno(1, 1, "08:00", "12:00"), new Dvokratno(1, 2, "16:00", "20:00")))),
                List.of(Iznimka.dvokratno(LocalDate.of(2026, 3, 8), "08:00", "12:00", "16:00", "24:00")));

        assertThat(client().prijaviRadnoVrijeme("12345678901", "POS001", radnoVrijeme, "10987654321").prihvacen()).isTrue();
    }

    @Test
    void potvrdaDrugeOperacijeNijePrihvat() {
        var racun = osnovniRacun().build();
        var datum = LocalDate.of(2026, 3, 10);
        var brisanje = new BrisanjeRadnogVremena(List.of(datum), List.of());
        var prijava = new RadnoVrijeme(List.of(Redovno.poDogovoru(datum, null, null)), List.of());
        try (var c = client()) {
            odgovor = Primjeri.tekst("/primjeri/b2c/PromijeniPodatkeRacunaOdgovor.xml").replace(">p005<", ">p001<");
            assertThatThrownBy(() -> c.promijeniPodatkeRacuna(racun, NacinPlacanja.K, null))
                    .isInstanceOf(FiskalizacijaException.class).hasMessageContaining("Neispravna potvrda");
            odgovor = Primjeri.tekst("/primjeri/b2c/PromijeniNacPlacOdgovor.xml").replace(">p001<", ">p005<");
            assertThatThrownBy(() -> c.promijeniNacPlac(racun, NacinPlacanja.K))
                    .isInstanceOf(FiskalizacijaException.class).hasMessageContaining("Neispravna potvrda");
            odgovor = Primjeri.tekst("/primjeri/b2c/ObrisiRadnoVrijemeOdgovor.xml").replace(">p004<", ">p003<");
            assertThatThrownBy(() -> c.obrisiRadnoVrijeme("12345678901", "POS001", brisanje, "10987654321"))
                    .isInstanceOf(FiskalizacijaException.class).hasMessageContaining("Neispravna potvrda");
            odgovor = Primjeri.tekst("/primjeri/b2c/PrijaviRadnoVrijemeOdgovor.xml").replace(">p003<", ">p004<");
            assertThatThrownBy(() -> c.prijaviRadnoVrijeme("12345678901", "POS001", prijava, "10987654321"))
                    .isInstanceOf(FiskalizacijaException.class).hasMessageContaining("Neispravna potvrda");
        }
    }

    @Test
    void brisanjeRadnogVremena() throws Exception {
        odgovor = Primjeri.tekst("/primjeri/b2c/ObrisiRadnoVrijemeOdgovor.xml");

        var rezultat = client().obrisiRadnoVrijeme("12345678901", "POS001",
                new BrisanjeRadnogVremena(List.of(LocalDate.of(2026, 3, 10)), List.of(LocalDate.of(2026, 3, 8))), "10987654321");

        assertThat(rezultat.prihvacen()).isTrue();
        var brisanje = element(element(poslano(), "PoslovniProstor"), "BrisanjeRadnogVremena");
        assertThat(tekst(element(brisanje, "Redovno"), "DatumOd")).isEqualTo("10.03.2026");
        assertThat(tekst(element(brisanje, "Iznimke"), "Datum")).isEqualTo("08.03.2026");
    }

    @Test
    void dohvatRadnogVremenaIzSluzbenogPrimjera() {
        odgovor = Primjeri.tekst("/primjeri/b2c/DohvatiRadnoVrijemeOdgovor.xml");

        var rezultat = client().dohvatiRadnoVrijeme("12345678901", "POS001", VrstaRadnogVremena.SVE, "10987654321");

        assertThat(rezultat.prihvacen()).isTrue();
        assertThat(rezultat.radnoVrijeme().iznimke()).isEmpty();
        assertThat(rezultat.radnoVrijeme().redovno()).singleElement().satisfies(r -> {
            assertThat(r.datumOd()).isEqualTo(LocalDate.of(2025, 12, 8));
            assertThat(r.parniNeparni()).hasSize(6).first().isEqualTo(new ParniNeparni(1, ParNepar.P, "08:30", "12:00"));
        });
    }

    @Test
    void neispravnoRadnoVrijemeUOdgovoruJeIznimka() {
        odgovor = Primjeri.tekst("/primjeri/b2c/DohvatiRadnoVrijemeOdgovor.xml").replace("<fis:ParNepar>P</fis:ParNepar>", "");

        assertThatThrownBy(() -> client().dohvatiRadnoVrijeme("12345678901", "POS001", VrstaRadnogVremena.SVE, "10987654321"))
                .isInstanceOf(FiskalizacijaException.class)
                .hasMessageContaining("radno vrijeme");
    }

    @Test
    void dohvatSGreskomIzSluzbenogPrimjera() {
        odgovor = Primjeri.tekst("/primjeri/b2c/DohvatiRadnoVrijemeOdgovorGreska.xml");

        var rezultat = client().dohvatiRadnoVrijeme("02994650199", "0306", VrstaRadnogVremena.REDOVNO, "02994650199");

        assertThat(rezultat.prihvacenBezProvjerePotpisa()).isFalse();
        assertThat(rezultat.greske()).singleElement().satisfies(g -> assertThat(g.sifra()).isEqualTo("s110"));
        assertThat(rezultat.radnoVrijeme().redovno()).isEmpty();
    }

    @Test
    void prijavaZaVisePoslovnicaVracaIshodSvake() throws Exception {
        odgovor = Primjeri.tekst("/primjeri/b2c/PrijaviRadnoVrijemeZaPoslovniceOdgovor.xml");
        var redovno = Redovno.jednokratno(LocalDate.of(2026, 3, 5), null, null, List.of(new Jednokratno(8, "09:00", "13:00")));
        var poslovnice = new ArrayList<Poslovnica>();
        for (String p : List.of("POS01", "POS02")) {
            poslovnice.add(Poslovnica.redovno(p, redovno));
        }
        poslovnice.add(Poslovnica.iznimka("POS03", Iznimka.jednokratno(LocalDate.of(2026, 3, 8), "10:00", "12:00")));

        var rezultat = client().prijaviRadnoVrijemeZaPoslovnice("12345678901", poslovnice, "10987654321");

        assertThat(rezultat.prihvacen()).isTrue();
        assertThat(rezultat.poslovnice()).extracting(PoslovnicaOdgovor::oznPosPr).containsExactly("POS01", "POS02", "POS03");
        assertThat(rezultat.poslovnice()).allSatisfy(p -> assertThat(p.poruka().sifraPoruke()).isEqualTo("p003"));
        assertThat(element(element(element(poslano(), "PoslovniProstori"), "Poslovnica"), "Redovno")).isNotNull();
    }

    @Test
    void odbijenaPoslovnicaIskljucujeGrupniPrihvat() {
        var xml = Primjeri.tekst("/primjeri/b2c/PrijaviRadnoVrijemeZaPoslovniceOdgovor.xml");
        var greska = "<fis:Greske><fis:Greska><fis:SifraGreske>s001</fis:SifraGreske></fis:Greska></fis:Greske>";
        var potvrda = "<fis:PorukaOdgovora>.*?</fis:PorukaOdgovora>";
        var redovno = Redovno.jednokratno(LocalDate.of(2026, 3, 5), null, null, List.of(new Jednokratno(8, "09:00", "13:00")));
        var poslovnice = List.of("POS01", "POS02", "POS03").stream().map(p -> Poslovnica.redovno(p, redovno)).toList();

        for (var poruka : List.of(xml.replaceFirst(potvrda, greska), xml.replaceAll(potvrda, greska), xml.replaceFirst(potvrda, ""),
                xml.replaceAll(potvrda, "<fis:PorukaOdgovora/>"))) {
            odgovor = poruka;
            var r = client().prijaviRadnoVrijemeZaPoslovnice("12345678901", poslovnice, "10987654321");

            assertThat(r.potpisOdgovora()).isEqualTo(PotpisOdgovora.ISPRAVAN);
            assertThat(r.poslovnice()).hasSize(3);
            assertThat(r.prihvacenBezProvjerePotpisa()).isFalse();
            assertThat(r.prihvacen()).isFalse();
        }
    }

    @Test
    void poslovniceMorajuOdgovaratiPoslanima() {
        var xml = Primjeri.tekst("/primjeri/b2c/PrijaviRadnoVrijemeZaPoslovniceOdgovor.xml");
        var redovno = Redovno.jednokratno(LocalDate.of(2026, 3, 5), null, null, List.of(new Jednokratno(8, "09:00", "13:00")));
        var poslovnice = List.of("POS03", "POS01", "POS02").stream().map(p -> Poslovnica.redovno(p, redovno)).toList();
        try (var c = client()) {
            odgovor = xml;
            assertThat(c.prijaviRadnoVrijemeZaPoslovnice("12345678901", poslovnice, "10987654321").prihvacen()).isTrue();
            for (var o : List.of(xml.replaceAll("(?m)^.*POS03.*$", ""), xml.replace("POS03", "POS02"))) {
                odgovor = o;
                assertThatThrownBy(() -> c.prijaviRadnoVrijemeZaPoslovnice("12345678901", poslovnice, "10987654321"))
                        .isInstanceOf(FiskalizacijaException.class).hasMessageContaining("Poslovnice");
            }
        }
    }

    private B2cClient client() {
        return B2cClient.builder(Okruzenje.TEST, potpisivac)
                .adresa(adresa())
                .povjerljiviCertifikati(Primjeri.sidra(potpisivac), List.of())
                .timeout(Duration.ofSeconds(5))
                .sat(Primjeri.SAT)
                .potpisnikOdgovora(c -> true)
                .build();
    }

    private URI adresa() {
        return URI.create("http://127.0.0.1:" + server.getPort() + "/FiskalizacijaServiceTest");
    }

    private Element poslano() throws Exception {
        return Xml.parsiraj(primljeno.get(0).getBody().utf8()).getDocumentElement();
    }

    private static Racun.Builder osnovniRacun() {
        return osnovniRacun(NacinPlacanja.G);
    }

    private static Racun.Builder osnovniRacun(NacinPlacanja nacin) {
        return Racun.builder("12345678903", LocalDateTime.of(2026, 3, 2, 10, 30, 15), new BrojRacuna("1", "POSL1", "1"),
                        new BigDecimal("12.50"), nacin, "12345678903")
                .pdv(List.of(new Porez(new BigDecimal("25.00"), new BigDecimal("10.00"), new BigDecimal("2.50"))));
    }

    /** Podaci iz primjera 9.1 tehničke specifikacije. */
    private static Racun sluzbeniPrimjer() {
        var deset = new BigDecimal("10.00");
        return Racun.builder("98765432198", LocalDateTime.of(2012, 9, 1, 21, 10, 34), new BrojRacuna("123456789", "POSL1", "12"),
                        new BigDecimal("145.68"), NacinPlacanja.K, "01234567890")
                .pdv(List.of(new Porez(new BigDecimal("25.00"), deset, new BigDecimal("2.50")),
                        new Porez(new BigDecimal("10.00"), deset, new BigDecimal("1.00")),
                        new Porez(new BigDecimal("0.00"), deset, new BigDecimal("0.00"))))
                .pnp(List.of(new Porez(new BigDecimal("3.00"), deset, new BigDecimal("0.30"))))
                .ostaliPor(List.of(new PorezOstalo("Porez na luksuz", new BigDecimal("15.00"), deset, new BigDecimal("1.50"))))
                .iznosOslobPdv(new BigDecimal("12.00"))
                .iznosMarza(new BigDecimal("13.00"))
                .iznosNePodlOpor(new BigDecimal("100.00"))
                .naknade(List.of(new Naknada("Povratna naknada", new BigDecimal("1.00"))))
                .zastKod("e4d909c290d0fb1ca068ffaddf22cbd0")
                .paragonBrRac("123/458/5")
                .specNamj("Navedeno kao primjer")
                .build();
    }

    private String potpisi(String xml) {
        try {
            var doc = Xml.parsiraj(xml);
            var tijelo = doc.getElementsByTagNameNS("http://schemas.xmlsoap.org/soap/envelope/", "Body").item(0);
            for (var n = tijelo.getFirstChild(); n != null; n = n.getNextSibling()) {
                if (n instanceof Element el && el.hasAttribute("Id")) {
                    XmlDsig.potpisi(el, el.getAttribute("Id"), potpisivac);
                    return Xml.serijaliziraj(doc);
                }
            }
            return xml;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Prvi potomak s lokalnim imenom u f73 namespaceu. */
    private static Element element(Element roditelj, String ime) {
        return (Element) roditelj.getElementsByTagNameNS(B2cZahtjevi.NS_F73, ime).item(0);
    }

    private static String tekst(Element roditelj, String ime) {
        var el = element(roditelj, ime);
        return el == null ? null : el.getTextContent();
    }

    /** Isti namespace, lokalna imena, redoslijed elemenata i tekst listova; prefiksi i praznine se zanemaruju. */
    private static boolean jednako(Element a, Element b) {
        if (!java.util.Objects.equals(a.getNamespaceURI(), b.getNamespaceURI()) || !a.getLocalName().equals(b.getLocalName())) {
            return false;
        }
        var djecaA = djeca(a);
        var djecaB = djeca(b);
        if (djecaA.isEmpty() && djecaB.isEmpty()) {
            return a.getTextContent().trim().equals(b.getTextContent().trim());
        }
        if (djecaA.size() != djecaB.size()) {
            return false;
        }
        for (int i = 0; i < djecaA.size(); i++) {
            if (!jednako(djecaA.get(i), djecaB.get(i))) {
                return false;
            }
        }
        return true;
    }

    private static List<Element> djeca(Element el) {
        var djeca = new ArrayList<Element>();
        for (Node n = el.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e) {
                djeca.add(e);
            }
        }
        return djeca;
    }
}

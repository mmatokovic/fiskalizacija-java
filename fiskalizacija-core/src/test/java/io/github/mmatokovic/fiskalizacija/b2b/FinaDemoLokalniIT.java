package io.github.mmatokovic.fiskalizacija.b2b;

import io.github.mmatokovic.fiskalizacija.Okruzenje;
import io.github.mmatokovic.fiskalizacija.Potpisivac;
import io.github.mmatokovic.fiskalizacija.Primjeri;
import io.github.mmatokovic.fiskalizacija.b2c.BrojRacuna;
import io.github.mmatokovic.fiskalizacija.b2c.Zki;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.w3c.dom.Attr;
import org.w3c.dom.Element;

import javax.xml.XMLConstants;
import javax.xml.crypto.dsig.XMLSignature;
import javax.xml.crypto.dsig.XMLSignatureFactory;
import javax.xml.crypto.dsig.dom.DOMValidateContext;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.interfaces.RSAPublicKey;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfEnvironmentVariable(named = "FISK_DEMO_P12", matches = ".+")
@EnabledIfEnvironmentVariable(named = "FISK_DEMO_PASSWORD", matches = ".+")
class FinaDemoLokalniIT {

    private static Potpisivac potpisivac;

    @BeforeAll
    static void ucitajDemoCertifikat() throws Exception {
        potpisivac = Potpisivac.izP12(Path.of(System.getenv("FISK_DEMO_P12")),
                System.getenv("FISK_DEMO_PASSWORD").toCharArray());
        var certifikat = potpisivac.certifikat();
        certifikat.checkValidity();
        var kljuc = assertInstanceOf(RSAPublicKey.class, certifikat.getPublicKey());
        assertEquals(3072, kljuc.getModulus().bitLength());
    }

    @Test
    void pripremiIPotvrdiPotpisIzlaznogERacunaBezSlanja() throws Exception {
        String xml = new String(Primjeri.eRacun("eRacun_PDV25.xml"), StandardCharsets.UTF_8)
                .replace("12345678901", "12345678903")
                .replace(">2025-", ">2026-");
        var racun = UblParser.racun(xml.getBytes(StandardCharsets.UTF_8));
        try (var client = B2bClient.builder(Okruzenje.TEST, potpisivac).build()) {
            var zahtjev = client.pripremiERacun(VrstaERacuna.IZLAZNI, List.of(racun));
            var factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            var dom = factory.newDocumentBuilder()
                    .parse(new ByteArrayInputStream(zahtjev.soap().getBytes(StandardCharsets.UTF_8)));
            var potpisi = dom.getElementsByTagNameNS(XMLSignature.XMLNS, "Signature");
            assertEquals(1, potpisi.getLength());
            var context = new DOMValidateContext(potpisivac.certifikat().getPublicKey(), potpisi.item(0));
            context.setProperty("org.jcp.xml.dsig.secureValidation", true);
            var elementi = dom.getElementsByTagName("*");
            for (int i = 0; i < elementi.getLength(); i++) {
                var element = (Element) elementi.item(i);
                var atributi = element.getAttributes();
                for (int j = 0; j < atributi.getLength(); j++) {
                    var atribut = (Attr) atributi.item(j);
                    if ("id".equals(atribut.getLocalName()) || "Id".equals(atribut.getLocalName())) {
                        context.setIdAttributeNS(element, atribut.getNamespaceURI(), atribut.getLocalName());
                    }
                }
            }
            var potpis = XMLSignatureFactory.getInstance("DOM").unmarshalXMLSignature(context);
            assertTrue(potpis.validate(context));
        }
    }

    @Test
    void izracunajStabilanZkiBezSlanja() {
        var datum = LocalDateTime.of(2026, 12, 19, 12, 0);
        var broj = new BrojRacuna("1", "POSL1", "1");
        var iznos = new BigDecimal("12.50");
        String zki = Zki.izracunaj(potpisivac, "12345678903", datum, broj, iznos);
        assertTrue(zki.matches("[0-9a-f]{32}"));
        assertEquals(zki, Zki.izracunaj(potpisivac, "12345678903", datum, broj, iznos));
    }
}

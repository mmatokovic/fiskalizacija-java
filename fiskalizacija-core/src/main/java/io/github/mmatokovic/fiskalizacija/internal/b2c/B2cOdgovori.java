package io.github.mmatokovic.fiskalizacija.internal.b2c;

import io.github.mmatokovic.fiskalizacija.b2c.Dvokratno;
import io.github.mmatokovic.fiskalizacija.b2c.Greska;
import io.github.mmatokovic.fiskalizacija.b2c.Iznimka;
import io.github.mmatokovic.fiskalizacija.b2c.Jednokratno;
import io.github.mmatokovic.fiskalizacija.b2c.ParNepar;
import io.github.mmatokovic.fiskalizacija.b2c.ParniNeparni;
import io.github.mmatokovic.fiskalizacija.b2c.PorukaOdgovora;
import io.github.mmatokovic.fiskalizacija.b2c.PoslovnicaOdgovor;
import io.github.mmatokovic.fiskalizacija.b2c.RadnoVrijeme;
import io.github.mmatokovic.fiskalizacija.b2c.Redovno;
import io.github.mmatokovic.fiskalizacija.internal.xml.Xml;
import org.w3c.dom.Element;

import javax.xml.crypto.dsig.XMLSignature;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Čita odgovore fiskalizacije u krajnjoj potrošnji (shema f73). Elementi se traže po lokalnom imenu. */
public final class B2cOdgovori {

    private B2cOdgovori() {
    }

    public static boolean ispravnaStruktura(Element zahtjev, Element odgovor) {
        if (!jednoznacno(odgovor, "Zaglavlje", "Jir", "Greske", "PorukaOdgovora", "PoslovniProstoriOdgovor", "PoslovniProstor")
                || !jednoznacno(Xml.dijete(odgovor, "Zaglavlje"), "IdPoruke")
                || !jednoznacno(Xml.dijete(odgovor, "PorukaOdgovora"), "SifraPoruke")
                || !jednoznacno(Xml.dijete(odgovor, "PoslovniProstor"), "RadnoVrijeme")) {
            return false;
        }
        switch (odgovor.getLocalName()) {
            case "DohvatiRadnoVrijemeOdgovor" -> {
                var prostor = Xml.dijete(odgovor, "PoslovniProstor");
                return prostor == null ? samoServisneGreske(odgovor) : istiPodaci(zahtjev, prostor, "Oib", "OznPosPr");
            }
            case "ProvjeraOdgovor" -> {
                return Xml.dijete(odgovor, "Racun") == null ? samoServisneGreske(odgovor) : ispravnaProvjera(zahtjev, odgovor);
            }
        }
        var grupa = Xml.dijete(odgovor, "PoslovniProstoriOdgovor");
        return grupa == null || Xml.djeca(grupa, "PoslovnicaOdgovor").stream().allMatch(p ->
                B2cZahtjevi.NS_F73.equals(p.getNamespaceURI()) && jednoznacno(p, "OznPosPr", "PorukaOdgovora", "Greske")
                        && jednoznacno(Xml.dijete(p, "PorukaOdgovora"), "SifraPoruke"));
    }

    private static boolean samoServisneGreske(Element odgovor) {
        for (var n = odgovor.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (!(n instanceof Element e)) {
                continue;
            }
            if (XMLSignature.XMLNS.equals(e.getNamespaceURI()) && "Signature".equals(e.getLocalName())) {
                continue;
            }
            if (!"Zaglavlje".equals(e.getLocalName()) && !"Greske".equals(e.getLocalName())) {
                return false;
            }
        }
        return Xml.dijete(odgovor, "Zaglavlje") != null && ispravneSifre(odgovor, false);
    }

    private static boolean ispravnaProvjera(Element zahtjev, Element odgovor) {
        var poslan = Xml.dijete(zahtjev, "Racun");
        var vracen = Xml.dijete(odgovor, "Racun");
        if (!jednoznacno(odgovor, "Racun") || !istiPodaci(poslan, vracen, "Oib", "DatVrijeme", "ZastKod",
                        "NacinPlac", "OibOper", "OznSlijed")
                || !jednoznacno(vracen, "BrRac", "IznosUkupno")
                || !istiPodaci(Xml.dijete(poslan, "BrRac"), Xml.dijete(vracen, "BrRac"), "BrOznRac", "OznPosPr", "OznNapUr")) {
            return false;
        }
        String iznos = Xml.tekst(vracen, "IznosUkupno");
        if (iznos == null || !iznos.matches("[+-]?[0-9]{1,15}[.][0-9]{2}")
                || new BigDecimal(iznos).compareTo(new BigDecimal(Xml.tekst(poslan, "IznosUkupno"))) != 0) {
            return false;
        }

        return ispravneSifre(odgovor, true);
    }

    // f73 propisuje sXXX, ali provjera vraća i vXXX.
    private static boolean ispravneSifre(Element odgovor, boolean dopustiProvjeru) {
        var greske = Xml.dijete(odgovor, "Greske");
        if (greske == null) {
            return false;
        }
        for (var n = greske.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && !"Greska".equals(e.getLocalName())) {
                return false;
            }
        }
        int brojPotvrda = 0;
        var zapisi = Xml.djeca(greske, "Greska");
        for (var g : zapisi) {
            if (!B2cZahtjevi.NS_F73.equals(g.getNamespaceURI()) || !jednoznacno(g, "SifraGreske", "PorukaGreske")
                    || g.getElementsByTagNameNS("*", "*").getLength() != 2) {
                return false;
            }
            String sifra = Xml.tekst(g, "SifraGreske");
            if (sifra == null || !sifra.matches(dopustiProvjeru ? "[sv][0-9]{3}" : "s[0-9]{3}")
                    || Xml.dijete(g, "PorukaGreske") == null) {
                return false;
            }
            if ("v100".equals(sifra)) {
                brojPotvrda++;
            }
        }
        return !zapisi.isEmpty() && brojPotvrda <= 1;
    }

    private static boolean istiPodaci(Element poslan, Element vracen, String... imena) {
        if (poslan == null || vracen == null || !jednoznacno(vracen, imena)) {
            return false;
        }
        for (String ime : imena) {
            var vrijednost = Xml.tekst(poslan, ime);
            var polje = Xml.dijete(vracen, ime);
            if (vrijednost == null || polje == null || polje.getElementsByTagNameNS("*", "*").getLength() != 0
                    || !vrijednost.equals(Xml.tekst(vracen, ime))) {
                return false;
            }
        }
        return true;
    }

    private static boolean jednoznacno(Element roditelj, String... imena) {
        if (roditelj == null) {
            return true;
        }
        for (String ime : imena) {
            var djeca = Xml.djeca(roditelj, ime);
            if (djeca.size() > 1 || !djeca.isEmpty() && !B2cZahtjevi.NS_F73.equals(djeca.getFirst().getNamespaceURI())) {
                return false;
            }
        }
        return true;
    }

    public static List<Greska> greske(Element roditelj) {
        var greske = new ArrayList<Greska>();
        var el = Xml.dijete(roditelj, "Greske");
        if (el != null) {
            for (var g : Xml.djeca(el, "Greska")) {
                greske.add(new Greska(Xml.tekst(g, "SifraGreske"), Xml.tekst(g, "PorukaGreske")));
            }
        }
        return greske;
    }

    public static PorukaOdgovora poruka(Element roditelj) {
        var el = Xml.dijete(roditelj, "PorukaOdgovora");
        return el == null ? null : new PorukaOdgovora(Xml.tekst(el, "SifraPoruke"), Xml.tekst(el, "Poruka"));
    }

    public static List<PoslovnicaOdgovor> poslovnice(Element odgovor) {
        var el = Xml.dijete(odgovor, "PoslovniProstoriOdgovor");
        if (el == null) {
            return List.of();
        }
        return Xml.djeca(el, "PoslovnicaOdgovor").stream()
                .map(p -> new PoslovnicaOdgovor(Xml.tekst(p, "OznPosPr"), poruka(p), greske(p)))
                .toList();
    }

    /** {@code null} ako odgovor nema {@code PoslovniProstor/RadnoVrijeme}. */
    public static RadnoVrijeme radnoVrijeme(Element odgovor) {
        var prostor = Xml.dijete(odgovor, "PoslovniProstor");
        var rv = prostor == null ? null : Xml.dijete(prostor, "RadnoVrijeme");
        if (rv == null) {
            return null;
        }
        var redovno = Xml.djeca(rv, "Redovno").stream().map(B2cOdgovori::redovno).toList();
        var iznimke = Xml.djeca(rv, "Iznimke").stream().map(B2cOdgovori::iznimka).toList();
        return new RadnoVrijeme(redovno, iznimke);
    }

    private static Redovno redovno(Element r) {
        var jednokratno = Xml.djeca(r, "Jednokratno").stream()
                .map(j -> new Jednokratno(broj(j, "DanUTjednu"), Xml.tekst(j, "RadnoVrijemeOd"), Xml.tekst(j, "RadnoVrijemeDo")))
                .toList();
        var dvokratno = Xml.djeca(r, "Dvokratno").stream()
                .map(d -> new Dvokratno(broj(d, "DanUTjednu"), broj(d, "DioDvokratnog"), Xml.tekst(d, "RadnoVrijemeOd"),
                        Xml.tekst(d, "RadnoVrijemeDo")))
                .toList();
        var parniNeparni = Xml.djeca(r, "ParniNeparni").stream()
                .map(p -> new ParniNeparni(broj(p, "DanUTjednu"), ParNepar.valueOf(Xml.tekst(p, "ParNepar")),
                        Xml.tekst(p, "RadnoVrijemeOd"), Xml.tekst(p, "RadnoVrijemeDo")))
                .toList();
        return new Redovno(datum(r, "DatumOd"), datum(r, "DatumDo"), Xml.tekst(r, "Napomena"), Xml.dijete(r, "PoDogovoru") != null,
                jednokratno, dvokratno, parniNeparni);
    }

    private static Iznimka iznimka(Element i) {
        var jednokratno = Xml.dijete(i, "Jednokratno");
        if (jednokratno != null) {
            return Iznimka.jednokratno(datum(i, "Datum"), Xml.tekst(jednokratno, "RadnoVrijemeOd"), Xml.tekst(jednokratno, "RadnoVrijemeDo"));
        }
        var dijelovi = new ArrayList<>(Xml.djeca(i, "Dvokratno"));
        if (dijelovi.size() != 2) {
            throw new IllegalArgumentException("Dvokratna iznimka mora imati dva dijela, a ima " + dijelovi.size());
        }
        dijelovi.sort(Comparator.comparingInt(d -> broj(d, "DioDvokratnog")));
        return Iznimka.dvokratno(datum(i, "Datum"), Xml.tekst(dijelovi.get(0), "RadnoVrijemeOd"), Xml.tekst(dijelovi.get(0), "RadnoVrijemeDo"),
                Xml.tekst(dijelovi.get(1), "RadnoVrijemeOd"), Xml.tekst(dijelovi.get(1), "RadnoVrijemeDo"));
    }




    private static int broj(Element roditelj, String lokalnoIme) {
        return Integer.parseInt(Xml.tekst(roditelj, lokalnoIme));
    }

    private static LocalDate datum(Element roditelj, String lokalnoIme) {
        String s = Xml.tekst(roditelj, lokalnoIme);
        return s == null ? null : LocalDate.parse(s, B2cZahtjevi.DATUM);
    }
}

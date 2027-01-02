package io.github.mmatokovic.fiskalizacija.b2c;

import io.github.mmatokovic.fiskalizacija.FinaCertifikati;
import io.github.mmatokovic.fiskalizacija.FiskalizacijaException;
import io.github.mmatokovic.fiskalizacija.NeispravanZahtjevException;
import io.github.mmatokovic.fiskalizacija.Okruzenje;
import io.github.mmatokovic.fiskalizacija.PotpisOdgovora;
import io.github.mmatokovic.fiskalizacija.Potpisivac;
import io.github.mmatokovic.fiskalizacija.internal.b2c.B2cOdgovori;
import io.github.mmatokovic.fiskalizacija.internal.b2c.B2cZahtjevi;
import io.github.mmatokovic.fiskalizacija.internal.http.Postavke;
import io.github.mmatokovic.fiskalizacija.internal.http.SoapPoziv;
import io.github.mmatokovic.fiskalizacija.internal.potpis.Subjekt;
import io.github.mmatokovic.fiskalizacija.internal.potpis.XmlDsig;
import io.github.mmatokovic.fiskalizacija.internal.xml.Xml;
import io.github.mmatokovic.fiskalizacija.internal.xml.Xsd;

import javax.net.ssl.SSLContext;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.security.cert.TrustAnchor;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Klijent za fiskalizaciju računa u krajnjoj potrošnji (B2C) prema tehničkoj specifikaciji v2.7.
 * Thread-safe; jednu instancu dijele svi pozivi.
 *
 * <p>Greška Sustava za fiskalizaciju je {@link Rezultat} s {@code prihvacen() == false}. Iznimke:
 * {@link NeispravanZahtjevException} kad poruka nije valjana (XSD, iznos s više od dvije decimale) i ništa se ne šalje,
 * {@link FiskalizacijaException} kad slanje ne uspije ili odgovor nije valjan, {@link IllegalStateException} kad
 * potpisivanje ne uspije (ključ mora biti RSA). Račun bez JIR-a izdaje se kupcu sa ZKI-jem i naknadno šalje s
 * {@code nakDost(true)}.
 *
 * <pre>{@code
 * var client = B2cClient.builder(Okruzenje.TEST, Potpisivac.izP12(p12, lozinka)).build();
 * var rezultat = client.racun(racun);
 * }</pre>
 */
public final class B2cClient implements AutoCloseable {

    private static final String SOAP_ACTION = "http://e-porezna.porezna-uprava.hr/fiskalizacija/2012/services/FiskalizacijaService/";
    private static final String CONTENT_TYPE = "text/xml; charset=utf-8";

    private final Postavke postavke;
    private final Potpisivac potpisivac;
    private final HttpClient http;

    private B2cClient(Builder b) {
        this.postavke = b.postavke;
        this.potpisivac = b.potpisivac;
        this.http = b.postavke.httpClient();
    }

    @Override
    public void close() {
        http.close();
    }

    /** Okruženje određuje adresu servisa i povjerljive FINA certifikate; {@code potpisivac} potpisuje zahtjeve. */
    public static Builder builder(Okruzenje okruzenje, Potpisivac potpisivac) {
        return new Builder(Objects.requireNonNull(okruzenje, "okruzenje"), Objects.requireNonNull(potpisivac, "potpisivac"));
    }

    /**
     * Fiskalizira račun ({@code RacunZahtjev}). Ako račun nema ZKI, klijent ga izračuna ({@link Zki}).
     *
     * @return ishod s JIR-om ili greškama
     * @throws NeispravanZahtjevException ako poruka ne prolazi XSD shemu; ništa se ne šalje
     * @throws FiskalizacijaException     ako poziv ne uspije ili odgovor nije valjan
     */
    public Rezultat racun(Racun racun) {
        String zastKod = zastKod(racun);
        return posalji(B2cZahtjevi.racun(racun, zastKod, postavke.sat()), zastKod, "racuni", "RacunOdgovor");
    }

    /** TEST provjera bez evidentiranja i izdavanja JIR-a. */
    public RezultatProvjere provjeriRacun(Racun racun) {
        return new RezultatProvjere(provjera(racun));
    }

    /**
     * Provjerava račun bez evidentiranja ({@code ProvjeraZahtjev}); postoji samo u testnom okruženju. Rezultati provjere
     * dolaze kao {@link Rezultat#greske()} sa šiframa {@code vXXX}.
     *
     * @see #provjeriRacun(Racun)
     */
    public Rezultat provjera(Racun racun) {
        if (postavke.okruzenje() != Okruzenje.TEST) {
            throw new IllegalStateException("Provjera računa dostupna je samo u TEST okruženju");
        }
        String zastKod = zastKod(racun);
        return posalji(B2cZahtjevi.provjera(racun, zastKod, postavke.sat()), zastKod, "provjera", "ProvjeraOdgovor");
    }

    /**
     * Mijenja način plaćanja fiskaliziranog računa, isti dan do ponoći. Specifikacija preporučuje
     * {@link #promijeniPodatkeRacuna}, a ovu metodu najavljuje za ukidanje.
     *
     * @param racun podaci računa kako su fiskalizirani, uključujući izvorni način plaćanja
     * @see #racun(Racun)
     */
    public Rezultat promijeniNacPlac(Racun racun, NacinPlacanja promijenjeniNacinPlac) {
        Objects.requireNonNull(promijenjeniNacinPlac, "promijenjeniNacinPlac");
        Racun.provjeriPlacanje(promijenjeniNacinPlac, racun.oibPrimateljaRacuna());
        String zastKod = zastKod(racun);
        return posalji(B2cZahtjevi.promijeniNacPlac(racun, zastKod, promijenjeniNacinPlac, postavke.sat()), zastKod, "promijeniNacPlac",
                "PromijeniNacPlacOdgovor");
    }

    /**
     * Mijenja način plaćanja i OIB primatelja fiskaliziranog računa, isti dan do ponoći. Vrijedi zadnja poslana promjena,
     * pa uvijek pošaljite oba podatka.
     *
     * @param racun                 podaci računa kako su fiskalizirani
     * @param nacinPlac             način plaćanja nakon promjene
     * @param oibPrimateljaRacuna   OIB primatelja nakon promjene, ili {@code null} da se obriše
     * @see #racun(Racun)
     */
    public Rezultat promijeniPodatkeRacuna(Racun racun, NacinPlacanja nacinPlac, String oibPrimateljaRacuna) {
        Objects.requireNonNull(nacinPlac, "nacinPlac");
        Racun.provjeriPlacanje(nacinPlac, oibPrimateljaRacuna);
        String zastKod = zastKod(racun);
        return posalji(B2cZahtjevi.promijeniPodatkeRacuna(racun, zastKod, nacinPlac, oibPrimateljaRacuna, postavke.sat()), zastKod,
                "promijeniPodatkeRacuna", "PromijeniPodatkeRacunaOdgovor");
    }

    /**
     * Prijavljuje napojnicu uz fiskalizirani račun, najkasnije dva dana nakon izdavanja.
     *
     * @param racun podaci računa kako su fiskalizirani
     * @see #racun(Racun)
     */
    public Rezultat napojnica(Racun racun, Napojnica napojnica) {
        Objects.requireNonNull(napojnica, "napojnica");
        String zastKod = zastKod(racun);
        return posalji(B2cZahtjevi.napojnica(racun, zastKod, napojnica, postavke.sat()), zastKod, "napojnica", "NapojnicaOdgovor");
    }

    /**
     * Prijavljuje buduća radna vremena poslovnog prostora (od sutra do najviše 45 dana unaprijed).
     *
     * @param oib      OIB obveznika
     * @param oznPosPr oznaka poslovnog prostora
     * @param oibOper  OIB operatera
     * @see #racun(Racun)
     */
    public Rezultat prijaviRadnoVrijeme(String oib, String oznPosPr, RadnoVrijeme radnoVrijeme, String oibOper) {
        Objects.requireNonNull(radnoVrijeme, "radnoVrijeme");
        // soapAction kao u službenom WSDL-u v1.10, iako upućuje na promijeniPodatkeRacuna
        return posalji(B2cZahtjevi.prijaviRadnoVrijeme(oib, oznPosPr, radnoVrijeme, oibOper, postavke.sat()), null,
                "promijeniPodatkeRacuna", "PrijaviRadnoVrijemeOdgovor");
    }

    /** Briše buduća radna vremena poslovnog prostora. */
    public Rezultat obrisiRadnoVrijeme(String oib, String oznPosPr, BrisanjeRadnogVremena brisanje, String oibOper) {
        Objects.requireNonNull(brisanje, "brisanje");
        return posalji(B2cZahtjevi.obrisiRadnoVrijeme(oib, oznPosPr, brisanje, oibOper, postavke.sat()), null, "obrisiRadnoVrijeme",
                "ObrisiRadnoVrijemeOdgovor");
    }

    /** Dohvaća aktivna i buduća radna vremena; rezultat je u {@link Rezultat#radnoVrijeme()}. */
    public Rezultat dohvatiRadnoVrijeme(String oib, String oznPosPr, VrstaRadnogVremena vrsta, String oibOper) {
        Objects.requireNonNull(vrsta, "vrsta");
        return posalji(B2cZahtjevi.dohvatiRadnoVrijeme(oib, oznPosPr, vrsta, oibOper, postavke.sat()), null, "dohvatiRadnoVrijeme",
                "DohvatiRadnoVrijemeOdgovor");
    }

    /**
     * Prijavljuje radno vrijeme za do 100 poslovnih prostora; ishod svakog je u {@link Rezultat#poslovnice()}.
     */
    public Rezultat prijaviRadnoVrijemeZaPoslovnice(String oib, List<Poslovnica> poslovnice, String oibOper) {
        var poslane = List.copyOf(poslovnice);
        var rezultat = posalji(B2cZahtjevi.prijaviRadnoVrijemeZaPoslovnice(oib, poslane, oibOper, postavke.sat()), null,
                "prijaviRadnoVrijemeZaPoslovnice", "PrijaviRadnoVrijemeZaPoslovniceOdgovor");
        var primljene = rezultat.poslovnice();
        var oznake = poslane.stream().map(Poslovnica::oznPosPr).sorted().toList();
        if (rezultat.greske().isEmpty() && (primljene.stream().anyMatch(p -> p.oznPosPr() == null)
                || !oznake.equals(primljene.stream().map(PoslovnicaOdgovor::oznPosPr).sorted().toList()))) {
            throw new FiskalizacijaException("Poslovnice u odgovoru ne odgovaraju zahtjevu",
                    rezultat.httpStatus(), rezultat.soapOdgovor(), null);
        }
        return rezultat;
    }

    /**
     * Provjera dostupnosti servisa; poruka se ne potpisuje.
     *
     * @return tekst iz {@code EchoResponse}
     * @throws FiskalizacijaException ako poziv ne uspije ili odgovor nema {@code EchoResponse}
     */
    public String echo(String poruka) {
        var odgovor = SoapPoziv.posalji(http, postavke.adresa(), postavke.timeout(), CONTENT_TYPE, SOAP_ACTION + "echo",
                Xml.serijaliziraj(B2cZahtjevi.echo(Objects.requireNonNull(poruka, "poruka"))));
        return SoapPoziv.odgovor(odgovor.status(), odgovor.tijelo(), "EchoResponse", List.of(B2cZahtjevi.NS_F73)).getTextContent();
    }

    private String zastKod(Racun racun) {
        return racun.zastKod() != null ? racun.zastKod() : Zki.izracunaj(potpisivac, racun);
    }

    private Rezultat posalji(B2cZahtjevi.Zahtjev zahtjev, String zastKod, String operacija, String odgovorElement) {
        XmlDsig.potpisi(zahtjev.element(), zahtjev.id(), potpisivac);
        if (postavke.xsdValidacija()) {
            var greske = Xsd.greske(zahtjev.element());
            if (!greske.isEmpty()) {
                throw new NeispravanZahtjevException(greske);
            }
        }
        String soap = Xml.serijaliziraj(zahtjev.dokument());
        var odgovor = SoapPoziv.posalji(http, postavke.adresa(), postavke.timeout(), CONTENT_TYPE, SOAP_ACTION + operacija, soap);
        Instant primljeno = postavke.sat().instant();
        int status = odgovor.status();
        String tijelo = odgovor.tijelo();

        var odgovorEl = SoapPoziv.odgovor(status, tijelo, odgovorElement, List.of(B2cZahtjevi.NS_F73));
        if (!B2cOdgovori.ispravnaStruktura(zahtjev.element(), odgovorEl)) {
            throw new FiskalizacijaException("Neispravna struktura " + odgovorElement, status, tijelo, null);
        }
        var greske = B2cOdgovori.greske(odgovorEl);
        String jir = Xml.tekst(odgovorEl, "Jir");
        if ("RacunOdgovor".equals(odgovorElement) && greske.isEmpty() && !QrKod.ispravanJir(jir)) {
            throw new FiskalizacijaException("Nedostaje jednoznačan ispravan JIR", status, tijelo, null);
        }
        var zaglavlje = Xml.dijete(odgovorEl, "Zaglavlje");
        String idPoruke = zaglavlje == null ? null : Xml.tekst(zaglavlje, "IdPoruke");
        boolean bezIdaUzGresku = (idPoruke == null || idPoruke.isEmpty()) && jir == null && !greske.isEmpty()
                && greske.stream().noneMatch(g -> "v100".equals(g.sifra()));
        if (!bezIdaUzGresku && !zahtjev.idPoruke().equals(idPoruke)) {
            throw new FiskalizacijaException("Odgovor je za poruku " + idPoruke + ", a poslana je " + zahtjev.idPoruke()
                    + " (HTTP " + status + ")", status, tijelo, null);
        }
        RadnoVrijeme radnoVrijeme;
        try {
            radnoVrijeme = B2cOdgovori.radnoVrijeme(odgovorEl);
        } catch (RuntimeException e) {
            throw new FiskalizacijaException("Neispravno radno vrijeme u odgovoru: " + e.getMessage() + " (HTTP " + status + ")",
                    status, tijelo, e);
        }
        var poruka = B2cOdgovori.poruka(odgovorEl);
        var poslovnice = B2cOdgovori.poslovnice(odgovorEl);
        if (greske.isEmpty()) {
            int brojPotvrda = (jir == null ? 0 : 1) + (poruka == null ? 0 : 1)
                    + (radnoVrijeme == null ? 0 : 1) + (poslovnice.isEmpty() ? 0 : 1);
            boolean potvrda = switch (odgovorElement) {
                case "RacunOdgovor" -> jir != null;
                case "DohvatiRadnoVrijemeOdgovor" -> radnoVrijeme != null;
                case "PrijaviRadnoVrijemeZaPoslovniceOdgovor" -> !poslovnice.isEmpty();
                case "PromijeniNacPlacOdgovor" -> poruka != null && "p001".equals(poruka.sifraPoruke());
                case "PromijeniPodatkeRacunaOdgovor" -> poruka != null && "p005".equals(poruka.sifraPoruke());
                case "NapojnicaOdgovor" -> poruka != null && "p002".equals(poruka.sifraPoruke());
                case "PrijaviRadnoVrijemeOdgovor" -> poruka != null && "p003".equals(poruka.sifraPoruke());
                case "ObrisiRadnoVrijemeOdgovor" -> poruka != null && "p004".equals(poruka.sifraPoruke());
                default -> false;
            };
            if (brojPotvrda != 1 || !potvrda) {
                throw new FiskalizacijaException("Neispravna potvrda za " + odgovorElement, status, tijelo, null);
            }
        }
        PotpisOdgovora potpis = postavke.provjeriPotpis(odgovorEl, null);
        return new Rezultat(zahtjev.idPoruke(), jir, zastKod, poruka, radnoVrijeme,
                poslovnice, greske, potpis, status, soap, tijelo, primljeno);
    }

    /** Postavke klijenta; zadane vrijednosti odgovaraju odabranom {@link Okruzenje}. */
    public static final class Builder {

        private final Potpisivac potpisivac;
        private Postavke postavke;

        private Builder(Okruzenje okruzenje, Potpisivac potpisivac) {
            this.potpisivac = potpisivac;
            this.postavke = Postavke.zadane(okruzenje, okruzenje.adresaB2c(),
                    Subjekt.potpisnik(okruzenje));
        }

        /** Za gateway ili reverse proxy ispred servisa; za forward proxy vidi {@link #proxy(ProxySelector)}. */
        public Builder adresa(URI adresa) {
            postavke = postavke.adresa(adresa);
            return this;
        }

        /**
         * Najdulje čekanje na spajanje i na odgovor; zadano 30 sekundi. Račun se obrađuje u najviše 2 sekunde, a radno
         * vrijeme oko 10, pa na naplatnom uređaju postavite kraće čekanje: račun bez JIR-a izdaje se i šalje naknadno.
         */
        public Builder timeout(Duration timeout) {
            postavke = postavke.timeout(timeout);
            return this;
        }

        /** Uključeno po defaultu: neispravna poruka se ne šalje nego baca {@link NeispravanZahtjevException}. */
        public Builder xsdValidacija(boolean ukljuceno) {
            postavke = postavke.xsdValidacija(ukljuceno);
            return this;
        }

        /** Umjesto zadanog konteksta, koji vjeruje FINA lancu ({@link FinaCertifikati#sslContext(Okruzenje)}). */
        public Builder sslContext(SSLContext ssl) {
            postavke = postavke.ssl(ssl);
            return this;
        }

        /** Povjerljivi CA za provjeru potpisa odgovora, umjesto ugrađenih FINA certifikata. */
        public Builder povjerljiviCertifikati(Set<TrustAnchor> sidra, List<X509Certificate> posrednici) {
            postavke = postavke.povjerljiviCertifikati(sidra, posrednici);
            return this;
        }

        /** Sat za vrijeme slanja u zaglavlju i za {@link Rezultat#primljeno()}; korisno u testovima. */
        public Builder sat(Clock sat) {
            postavke = postavke.sat(sat);
            return this;
        }

        /** Forward proxy za HTTP vezu prema Poreznoj, npr. {@code ProxySelector.of(new InetSocketAddress("proxy", 8080))}. */
        public Builder proxy(ProxySelector proxy) {
            postavke = postavke.proxy(proxy);
            return this;
        }

        /**
         * Zamjenjuje zadanu provjeru CN-a i OIB-a potpisnika (Ministarstvo financija u produkciji,
         * APIS IT u testu). Provjera potpisa i lanca do povjerljivih CA ostaje obvezna.
         */
        public Builder potpisnikOdgovora(Predicate<X509Certificate> provjera) {
            postavke = postavke.potpisnikOdgovora(provjera);
            return this;
        }

        public B2cClient build() {
            return new B2cClient(this);
        }
    }
}

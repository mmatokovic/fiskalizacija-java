package io.github.mmatokovic.fiskalizacija.eracun;

import io.github.mmatokovic.fiskalizacija.Oib;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Objects;

/**
 * Domaći račun u eurima za dvije stranke u sustavu PDV-a (P1, 380).
 * Datum isporuke može biti {@code null}. Stavke su bez popusta i dodatnih troškova.
 */
public record ERacun(
        String broj,
        LocalDate datumIzdavanja,
        LocalTime vrijemeIzdavanja,
        LocalDate datumDospijeca,
        LocalDate datumIsporuke,
        Stranka izdavatelj,
        Stranka primatelj,
        Operater operater,
        Placanje placanje,
        List<StavkaRacuna> stavke) {

    public ERacun {
        obvezan(broj, "Broj računa");
        Objects.requireNonNull(datumIzdavanja, "datumIzdavanja");
        Objects.requireNonNull(vrijemeIzdavanja, "vrijemeIzdavanja");
        Objects.requireNonNull(datumDospijeca, "datumDospijeca");
        Objects.requireNonNull(izdavatelj, "izdavatelj");
        Objects.requireNonNull(primatelj, "primatelj");
        if (primatelj.pravniPodaci() != null) {
            throw new IllegalArgumentException("BT-33 odnosi se samo na izdavatelja");
        }
        Objects.requireNonNull(operater, "operater");
        Objects.requireNonNull(placanje, "placanje");
        stavke = List.copyOf(stavke);
    }

    /** Dodatni pravni podaci (BT-33) neobvezni su i odnose se samo na izdavatelja. */
    public record Stranka(
            String naziv,
            String oib,
            String ulica,
            String mjesto,
            String postanskiBroj,
            String pravniPodaci) {

        public Stranka {
            obvezan(naziv, "Naziv stranke");
            provjeriOib(oib);
            obvezan(ulica, "Ulica");
            obvezan(mjesto, "Mjesto");
            obvezan(postanskiBroj, "Poštanski broj");
        }
    }

    public record Operater(
            String oznaka,
            String oib) {

        public Operater {
            obvezan(oznaka, "Oznaka operatera");
            provjeriOib(oib);
        }
    }

    /** Kreditni transfer (30). Opis i poziv na broj mogu biti {@code null}. */
    public record Placanje(
            String iban,
            String opis,
            String pozivNaBroj) {

        public Placanje {
            obvezan(iban, "IBAN");
        }
    }

    private static void provjeriOib(String oib) {
        if (!Oib.ispravan(oib)) {
            throw new IllegalArgumentException("Neispravan OIB");
        }
    }

    static void obvezan(String vrijednost, String naziv) {
        if (vrijednost == null || vrijednost.isBlank()) {
            throw new IllegalArgumentException(naziv + " ne smije biti prazan");
        }
    }
}

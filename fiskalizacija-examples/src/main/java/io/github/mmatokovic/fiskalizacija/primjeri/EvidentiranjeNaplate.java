package io.github.mmatokovic.fiskalizacija.primjeri;

import io.github.mmatokovic.fiskalizacija.b2b.NacinPlacanja;
import io.github.mmatokovic.fiskalizacija.b2b.Naplata;

import java.time.LocalDate;
import java.time.ZoneId;

/** Prijavljuje punu naplatu već evidentiranog izlaznog eRačuna na testnom okruženju. */
public final class EvidentiranjeNaplate {

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            throw new IllegalArgumentException("Navedite XML već evidentiranog eRačuna");
        }
        var racun = TestnoOkruzenje.validirajIProcitaj(TestnoOkruzenje.eRacun(args));
        try (var klijent = TestnoOkruzenje.klijent()) {
            var naplata = new Naplata(racun.brojDokumenta(), racun.datumIzdavanja(),
                    racun.izdavatelj().oibPorezniBroj(), racun.primatelj().oibPorezniBroj(),
                    LocalDate.now(ZoneId.of("Europe/Zagreb")), racun.ukupanIznos().iznosKojiDospijevaZaPlacanje(),
                    NacinPlacanja.T);
            TestnoOkruzenje.ispisi("Naplata", klijent.evidentirajNaplatu(naplata));
        }
    }
}

package io.github.mmatokovic.fiskalizacija.primjeri;

import io.github.mmatokovic.fiskalizacija.b2b.VrstaERacuna;

/** Validira izlazni eRačun i fiskalizira ga na testnom okruženju. */
public final class EvidentiranjeERacuna {

    public static void main(String[] args) throws Exception {
        var racun = TestnoOkruzenje.validirajIProcitaj(TestnoOkruzenje.eRacun(args));
        try (var klijent = TestnoOkruzenje.klijent()) {
            var rezultat = klijent.evidentirajERacun(VrstaERacuna.IZLAZNI, racun);
            TestnoOkruzenje.ispisi("eRačun " + racun.brojDokumenta(), rezultat);
        }
    }
}

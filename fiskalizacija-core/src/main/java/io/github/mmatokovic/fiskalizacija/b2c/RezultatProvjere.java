package io.github.mmatokovic.fiskalizacija.b2c;

import io.github.mmatokovic.fiskalizacija.PotpisOdgovora;

import java.util.List;

/** Ishod TEST provjere računa. Pozitivna provjera ne potvrđuje evidentiranje. */
public final class RezultatProvjere {

    private final Rezultat odgovor;

    RezultatProvjere(Rezultat odgovor) {
        this.odgovor = odgovor;
    }

    public enum Ishod {
        ISPRAVAN,
        GRESKE,
        NEPOTVRDEN
    }

    /** Samo potvrđen potpis i jedina šifra v100 daju {@code ISPRAVAN}. */
    public Ishod ishod() {
        if (odgovor.potpisOdgovora() != PotpisOdgovora.ISPRAVAN) {
            return Ishod.NEPOTVRDEN;
        }
        return odgovor.provjeraIspravna() ? Ishod.ISPRAVAN : Ishod.GRESKE;
    }

    /**
     * Greške provjere i servisa bez pozitivne šifre v100.
     * @throws IllegalStateException ako potpis odgovora nije potvrđen
     */
    public List<Greska> greske() {
        if (ishod() == Ishod.NEPOTVRDEN) {
            throw new IllegalStateException("Potpis odgovora nije ispravan: " + odgovor.potpisOdgovora());
        }
        return odgovor.greske().stream().filter(g -> !"v100".equals(g.sifra())).toList();
    }

    /** Izvorni rezultat sa svim šiframa, potpisom i SOAP porukama za arhivu. */
    public Rezultat odgovor() {
        return odgovor;
    }
}

package io.github.mmatokovic.fiskalizacija.eracun;

import java.util.List;
import java.util.Objects;

/**
 * Svi nalazi i ishod validacije jednog eRačuna.
 *
 * @param nalazi nalazi po slojevima
 * @param verzijaHrPravila odabrana verzija HR CIUS pravila, ili {@code null} ako pravila nisu odabrana
 * @param ishod ukupni ishod, uključujući nedovršenu validaciju
 */
public record RezultatValidacije(
        List<Nalaz> nalazi,
        String verzijaHrPravila,
        Ishod ishod) {

    public RezultatValidacije {
        nalazi = List.copyOf(nalazi);
        Objects.requireNonNull(ishod, "ishod");
        if (ishod == Ishod.ISPRAVAN && nalazi.stream().anyMatch(n -> n.razina() == Nalaz.Razina.GRESKA)) {
            throw new IllegalArgumentException("Ispravan rezultat ne može sadržavati greške");
        }
    }

    /** @deprecated Koristite {@link #sazmiNalaze(List)} ili sačuvajte sve tri komponente rezultata. */
    @Deprecated
    public RezultatValidacije(List<Nalaz> nalazi) {
        this(nalazi, null, ishodNalaza(nalazi));
    }

    /** Bez podatka o dovršenosti validacije nalazi bez grešaka daju ishod NEPOTPUN. */
    public static RezultatValidacije sazmiNalaze(List<Nalaz> nalazi) {
        return new RezultatValidacije(nalazi, null, ishodNalaza(nalazi));
    }

    private static Ishod ishodNalaza(List<Nalaz> nalazi) {
        return nalazi.stream().anyMatch(n -> n.razina() == Nalaz.Razina.GRESKA)
                ? Ishod.NEISPRAVAN : Ishod.NEPOTPUN;
    }

    public enum Ishod {
        ISPRAVAN,
        NEISPRAVAN,
        NEPOTPUN
    }

    /** Nema grešaka i validacija je završila; upozorenja su dopuštena. */
    public boolean ispravan() {
        return ishod == Ishod.ISPRAVAN;
    }

    public List<Nalaz> greske() {
        return nalazi.stream().filter(n -> n.razina() == Nalaz.Razina.GRESKA).toList();
    }

    public List<Nalaz> upozorenja() {
        return nalazi.stream().filter(n -> n.razina() == Nalaz.Razina.UPOZORENJE).toList();
    }
}

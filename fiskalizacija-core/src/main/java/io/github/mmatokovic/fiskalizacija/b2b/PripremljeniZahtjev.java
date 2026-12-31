package io.github.mmatokovic.fiskalizacija.b2b;

import io.github.mmatokovic.fiskalizacija.Okruzenje;

/**
 * Potpisan zahtjev za odabrano okruženje. XSD se provjerava ako je uključen. Šalje se s
 * {@link B2bClient#posalji(PripremljeniZahtjev)} ili vlastitim HTTP klijentom, a odgovor se tada predaje
 * {@link B2bClient#obradiOdgovor(PripremljeniZahtjev, int, String)}.
 */
public final class PripremljeniZahtjev {

    private final Okruzenje okruzenje;
    private final String idZahtjeva;
    private final String soap;
    private final String odgovorElement;

    PripremljeniZahtjev(Okruzenje okruzenje, String idZahtjeva, String soap, String odgovorElement) {
        this.okruzenje = okruzenje;
        this.idZahtjeva = idZahtjeva;
        this.soap = soap;
        this.odgovorElement = odgovorElement;
    }

    public String idZahtjeva() {
        return idZahtjeva;
    }

    /** Potpisana SOAP poruka; šalje se bez ikakvih izmjena, inače potpis više ne vrijedi. */
    public String soap() {
        return soap;
    }

    void provjeriOkruzenje(Okruzenje cilj) {
        if (okruzenje != cilj) {
            throw new IllegalArgumentException("Zahtjev je pripremljen za drugo okruženje");
        }
    }

    String odgovorElement() {
        return odgovorElement;
    }
}

package io.github.mmatokovic.fiskalizacija;



/** Ishod provjere potpisa odgovora; library ne odlučuje umjesto korisnika što s njim napraviti. */
public enum PotpisOdgovora {
    /**
     * Potpis je ispravan, a certifikat odgovara postavkama potpisnika i vodi do povjerljivog CA.
     * Provjera potpisa ne provjerava opoziv certifikata (CRL/OCSP).
     */
    ISPRAVAN,
    /** Potpis ne odgovara sadržaju ili se ne može provjeriti. */
    NEISPRAVAN,
    /** Potpis je kriptografski ispravan, ali certifikat potpisnika ne vodi do povjerljivog CA. */
    NEPOUZDAN_CERTIFIKAT,
    /** Odgovor nema potpis. */
    NEDOSTAJE
}

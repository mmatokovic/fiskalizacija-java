package io.github.mmatokovic.fiskalizacija.b2b;

import io.github.mmatokovic.fiskalizacija.PotpisOdgovora;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Ishod {@code OvlastenjaFiskalizacijeZahtjev} (specifikacija 2.0, pogl. 6).
 *
 * @param idZahtjeva                      vrijednost atributa {@code id} poslanog zahtjeva
 * @param ovlasteniOibiBezProvjerePotpisa {@code ovlasteniOib} iz odgovora, bez obzira na potpis; neuspješan odgovor
 *                                        iz primjera specifikacije ima prazan {@code ovlasteniOib}, pa je lista prazna
 * @param potpisOdgovora                  rezultat provjere potpisa odgovora
 * @param httpStatus                      HTTP status odgovora
 * @param soapZahtjev                     potpisani zahtjev točno onako kako je poslan
 * @param soapOdgovor                     odgovor točno onako kako je primljen
 * @param primljeno                       kad je odgovor primljen
 * @param greska                          servisna greška ili {@code null}. Prije uporabe provjerite potpis odgovora.
 */
public record OvlastenjaFiskalizacije(
        String idZahtjeva,
        List<String> ovlasteniOibiBezProvjerePotpisa,
        PotpisOdgovora potpisOdgovora,
        int httpStatus,
        String soapZahtjev,
        String soapOdgovor,
        Instant primljeno,
        Greska greska) {

    public OvlastenjaFiskalizacije(String idZahtjeva, List<String> ovlasteniOibiBezProvjerePotpisa,
            PotpisOdgovora potpisOdgovora, int httpStatus, String soapZahtjev, String soapOdgovor, Instant primljeno) {
        this(idZahtjeva, ovlasteniOibiBezProvjerePotpisa, potpisOdgovora, httpStatus, soapZahtjev, soapOdgovor, primljeno, null);
    }

    public OvlastenjaFiskalizacije {
        ovlasteniOibiBezProvjerePotpisa = List.copyOf(ovlasteniOibiBezProvjerePotpisa);
        Objects.requireNonNull(potpisOdgovora, "potpisOdgovora");
        if (greska != null && !ovlasteniOibiBezProvjerePotpisa.isEmpty()) {
            throw new IllegalArgumentException("Servisna greška ne može sadržavati ovlaštenja");
        }
    }

    /** @throws IllegalStateException ako potpis odgovora nije ispravan ili je servis vratio grešku */
    public List<String> ovlasteniOibi() {
        if (potpisOdgovora != PotpisOdgovora.ISPRAVAN) {
            throw new IllegalStateException("Potpis odgovora nije ispravan: " + potpisOdgovora);
        }
        if (greska != null) {
            throw new IllegalStateException("Greška pri dohvatu ovlaštenja: " + greska.sifra());
        }
        return ovlasteniOibiBezProvjerePotpisa;
    }

    /** Bez OIB-a i sirovih SOAP poruka. */
    @Override
    public String toString() {
        return "OvlastenjaFiskalizacije[idZahtjeva=" + idZahtjeva + ", brojOvlastenih=" + ovlasteniOibiBezProvjerePotpisa.size()
                + ", greska=" + greska + ", potpisOdgovora=" + potpisOdgovora + ", httpStatus=" + httpStatus + ", primljeno=" + primljeno + "]";
    }
}

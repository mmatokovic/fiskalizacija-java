package io.github.mmatokovic.fiskalizacija.b2c;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Sadržaj QR koda na računu (tehnička specifikacija v2.7, poglavlje 2.7): poveznica na provjeru računa s JIR-om ili
 * ZKI-jem, vremenom izdavanja i iznosom u centima. Sliku QR koda iscrtava vaš ispis računa.
 */
public final class QrKod {

    private static final String ADRESA = "https://porezna.gov.hr/rn";
    private static final DateTimeFormatter DATUM_VRIJEME = DateTimeFormatter.ofPattern("yyyyMMdd_HHmm");

    static boolean ispravanJir(String jir) {
        return jir != null && jir.matches("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}");
    }

    private QrKod() {
    }

    /** Za fiskalizirani račun. */
    public static String poveznica(String jir, LocalDateTime datVrijeme, BigDecimal iznosUkupno) {
        if (!ispravanJir(jir)) {
            throw new IllegalArgumentException("Neispravan JIR");
        }
        return poveznica("jir", jir, datVrijeme, iznosUkupno);
    }

    /** Za račun bez JIR-a, npr. kad Sustav za fiskalizaciju nije bio dostupan. */
    public static String poveznicaZki(String zastKod, LocalDateTime datVrijeme, BigDecimal iznosUkupno) {
        if (!zastKod.matches("[a-f0-9]{32}")) {
            throw new IllegalArgumentException("Neispravan ZKI");
        }
        return poveznica("zki", zastKod, datVrijeme, iznosUkupno);
    }

    /** Za {@link Rezultat}: s JIR-om samo za potvrđeni prihvat, inače sa ZKI-jem. */
    public static String poveznica(Rezultat rezultat, Racun racun) {
        return rezultat.prihvacen() && rezultat.jir() != null
                ? poveznica(rezultat.jir(), racun.datVrijeme(), racun.iznosUkupno())
                : poveznicaZki(rezultat.zastKod(), racun.datVrijeme(), racun.iznosUkupno());
    }

    private static String poveznica(String parametar, String vrijednost, LocalDateTime datVrijeme, BigDecimal iznos) {
        String centi;
        try {
            centi = iznos.movePointRight(2).setScale(0).toPlainString();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("Iznos smije imati najviše dvije decimale: " + iznos.toPlainString(), e);
        }
        if (centi.length() > 10) {
            throw new IllegalArgumentException("Iznos u centima smije imati najviše 10 znakova: " + centi);
        }
        return ADRESA + "?" + parametar + "=" + vrijednost + "&datv=" + datVrijeme.format(DATUM_VRIJEME) + "&izn=" + centi;
    }
}

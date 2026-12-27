package io.github.mmatokovic.fiskalizacija.primjeri;

import io.github.mmatokovic.fiskalizacija.PotpisOdgovora;
import io.github.mmatokovic.fiskalizacija.b2b.Odgovor;
import io.github.mmatokovic.fiskalizacija.b2c.Rezultat;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class IshodTest {

    @Test
    void odbijanjeBezGreske() {
        var rezultat = new io.github.mmatokovic.fiskalizacija.b2b.Rezultat("id", new Odgovor("odgovor", false, null),
                PotpisOdgovora.ISPRAVAN, 200, "", "", Instant.EPOCH);
        assertEquals("odbijeno bez opisa greške", TestnoOkruzenje.ishod(rezultat));
    }

    @Test
    void jirBezPotpisaNijePotvrdaNiRazlogZaPonovnoSlanje() {
        assertEquals("Potpis odgovora: NEDOSTAJE. Provjerite status prije ponovnog slanja.",
                FiskalizacijaRacuna.ishod(racun(PotpisOdgovora.NEDOSTAJE)));
    }

    @Test
    void potvrdenJir() {
        assertEquals("JIR: jir", FiskalizacijaRacuna.ishod(racun(PotpisOdgovora.ISPRAVAN)));
    }

    private static Rezultat racun(PotpisOdgovora potpis) {
        return new Rezultat("id", "jir", "zki", null, null, List.of(), List.of(), potpis, 200, "", "", Instant.EPOCH);
    }
}

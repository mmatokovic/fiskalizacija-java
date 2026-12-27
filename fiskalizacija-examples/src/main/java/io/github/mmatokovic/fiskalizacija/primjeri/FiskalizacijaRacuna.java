package io.github.mmatokovic.fiskalizacija.primjeri;

import io.github.mmatokovic.fiskalizacija.PotpisOdgovora;
import io.github.mmatokovic.fiskalizacija.b2c.BrojRacuna;
import io.github.mmatokovic.fiskalizacija.b2c.NacinPlacanja;
import io.github.mmatokovic.fiskalizacija.b2c.Porez;
import io.github.mmatokovic.fiskalizacija.b2c.QrKod;
import io.github.mmatokovic.fiskalizacija.b2c.Racun;
import io.github.mmatokovic.fiskalizacija.b2c.Rezultat;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Fiskalizira račun u krajnjoj potrošnji (Fiskalizacija 1.0) na testnom okruženju i ispisuje JIR, ZKI i poveznicu
 * za QR kod. Treba i {@code FISK_OZN_POS_PR}, poslovni prostor otvoren na OIB demo certifikata.
 */
public final class FiskalizacijaRacuna {

    public static void main(String[] args) {
        String oib = TestnoOkruzenje.oib();
        var racun = Racun.builder(oib, LocalDateTime.now(ZoneId.of("Europe/Zagreb")).truncatedTo(ChronoUnit.SECONDS),
                        new BrojRacuna(String.valueOf(System.currentTimeMillis() % 1_000_000_000L), TestnoOkruzenje.oznPosPr(), "1"),
                        new BigDecimal("12.50"), NacinPlacanja.G, oib)
                .pdv(List.of(new Porez(new BigDecimal("25.00"), new BigDecimal("10.00"), new BigDecimal("2.50"))))
                .build();

        try (var klijent = TestnoOkruzenje.b2cKlijent()) {
            var rezultat = klijent.racun(racun);
            System.out.println(ishod(rezultat));
            System.out.println("ZKI: " + rezultat.zastKod());
            if (rezultat.prihvacen() && rezultat.jir() != null) {
                System.out.println("QR:  " + QrKod.poveznica(rezultat, racun));
            }
        }
    }

    static String ishod(Rezultat rezultat) {
        if (rezultat.potpisOdgovora() != PotpisOdgovora.ISPRAVAN) {
            return "Potpis odgovora: " + rezultat.potpisOdgovora() + ". Provjerite status prije ponovnog slanja.";
        }
        if (!rezultat.greske().isEmpty()) {
            return "Greške: " + rezultat.greske();
        }
        return rezultat.jir() == null ? "Nedostaje JIR. Provjerite status računa." : "JIR: " + rezultat.jir();
    }
}

import io.github.mmatokovic.fiskalizacija.b2b.*;
import io.github.mmatokovic.fiskalizacija.eracun.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

class ConsumerIT {
    public static void main(String[] args) {
        var datum = LocalDate.of(2026, 12, 1);
        var stavka = StavkaRacuna.sPdv("Proizvod", BigDecimal.ONE, "H87",
                BigDecimal.valueOf(100), BigDecimal.valueOf(25), "62.20.20");
        var racun = new ERacun("1-P1-1", datum, LocalTime.NOON, datum.plusDays(30), datum,
                new ERacun.Stranka("A d.o.o.", "12345678903", "Ulica 1", "Zagreb", "10000", "Trgovački sud"),
                new ERacun.Stranka("B d.o.o.", "11111111119", "Ulica 2", "Rijeka", "51000", null),
                new ERacun.Operater("Operater1", "12345678903"),
                new ERacun.Placanje("HR1210010051863000160", "Opis", "HR00 123456"), List.of(stavka));
        var xml = UblGenerator.generiraj(racun);
        if (!racun.broj().equals(UblParser.racun(xml).brojDokumenta()) || !ERacunValidator.validiraj(xml).ispravan()) {
            throw new AssertionError("Invoice");
        }
        var odbijanje = new Odbijanje(racun.broj(), datum, "12345678903", "11111111119",
                datum.plusDays(1), VrstaRazlogaOdbijanja.U, "Test");
        if (UblOdgovor.odbij("789", LocalTime.NOON, odbijanje).length == 0) {
            throw new AssertionError("ApplicationResponse");
        }
    }
}

package io.github.mmatokovic.fiskalizacija.primjeri;

import io.github.mmatokovic.fiskalizacija.eracun.ERacun;
import io.github.mmatokovic.fiskalizacija.eracun.KategorijaPdv;
import io.github.mmatokovic.fiskalizacija.eracun.StavkaRacuna;
import io.github.mmatokovic.fiskalizacija.eracun.UblGenerator;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/** Izrada lokalnog primjera prijenosa porezne obveze, bez slanja. */
public final class IzradaERacuna {

    private IzradaERacuna() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 1) {
            throw new IllegalArgumentException("Navedite putanju nove XML datoteke");
        }
        var xml = primjer();
        var racun = TestnoOkruzenje.validirajIProcitaj(xml);
        Files.write(Path.of(args[0]), xml, StandardOpenOption.CREATE_NEW);
        System.out.println(racun.brojDokumenta() + " " + racun.ukupanIznos().iznosSPdv() + " " + racun.valuta());
    }

    static byte[] primjer() {
        var stavka = new StavkaRacuna("Proizvod", BigDecimal.ONE, "H87", new BigDecimal("100.00"),
                null, KategorijaPdv.AE, BigDecimal.ZERO, "62.20.20");
        var racun = new ERacun("1-P1-1", LocalDate.of(2026, 12, 1), LocalTime.NOON,
                LocalDate.of(2026, 12, 31), LocalDate.of(2026, 9, 25),
                new ERacun.Stranka("TVRTKA A d.o.o.", "12345678903", "Ulica 1", "ZAGREB", "10000",
                        "Osnovano na trgovačkom sudu, temeljni kapital"),
                new ERacun.Stranka("Tvrtka B d.o.o.", "11111111119", "Ulica 2", "RIJEKA", "51000", null),
                new ERacun.Operater("Operater1", "12345678903"),
                new ERacun.Placanje("HR1210010051863000160", "Opis plaćanja", "HR00 123456"), List.of(stavka));
        return UblGenerator.generirajPrijenosPorezneObveze(racun, "Prijenos porezne obveze čl...");
    }
}

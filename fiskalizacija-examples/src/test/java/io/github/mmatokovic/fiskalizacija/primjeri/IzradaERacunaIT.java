package io.github.mmatokovic.fiskalizacija.primjeri;

import io.github.mmatokovic.fiskalizacija.Okruzenje;
import io.github.mmatokovic.fiskalizacija.Potpisivac;
import io.github.mmatokovic.fiskalizacija.b2b.B2bClient;
import io.github.mmatokovic.fiskalizacija.b2b.UblParser;
import io.github.mmatokovic.fiskalizacija.b2b.VrstaERacuna;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class IzradaERacunaIT {

    @Test
    void pripremiPotpisaniZahtjevBezSlanja(@TempDir Path mapa) throws IOException {
        var putanja = mapa.resolve("prijenos.xml");
        IzradaERacuna.main(new String[]{putanja.toString()});
        var racun = UblParser.racun(Files.readAllBytes(putanja));
        try (var in = getClass().getResourceAsStream("/test-potpis.p12");
             var klijent = B2bClient.builder(Okruzenje.TEST, Potpisivac.izP12(in, "test1234".toCharArray())).build()) {
            var zahtjev = klijent.pripremiERacun(VrstaERacuna.IZLAZNI, List.of(racun));
            assertTrue(zahtjev.soap().contains("SignatureValue"));
            assertTrue(zahtjev.soap().contains("HR:AE"));
        }
    }
}

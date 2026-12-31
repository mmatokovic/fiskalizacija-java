package io.github.mmatokovic.fiskalizacija.primjeri;

import io.github.mmatokovic.fiskalizacija.eracun.ERacunValidator;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Validira eRačun prema UBL XSD-u, EN 16931 i HR CIUS pravilima. Ne treba certifikat. */
public final class ValidacijaERacuna {

    public static void main(String[] args) throws Exception {
        byte[] xml = args.length > 0
                ? Files.readAllBytes(Path.of(args[0]))
                : TestnoOkruzenje.primjer().getBytes(StandardCharsets.UTF_8);

        var rezultat = ERacunValidator.validiraj(xml);

        System.out.println("HR CIUS: " + rezultat.verzijaHrPravila());
        rezultat.nalazi().forEach(n -> System.out.println(n.sloj() + " " + n.razina() + " " + n.pravilo() + ": " + n.poruka()));
        System.out.println(switch (rezultat.ishod()) {
            case ISPRAVAN -> "eRačun je ispravan";
            case NEISPRAVAN -> "eRačun nije ispravan";
            case NEPOTPUN -> "Validacija eRačuna nije dovršena";
        });
    }
}

package io.github.mmatokovic.fiskalizacija.eracun;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

final class Primjeri {

    private Primjeri() {
    }

    static String primjer(String ime) {
        try {
            return uskladi(Files.readString(putanja("/primjeri/eracuni/" + ime)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Službeni primjeri datirani su 2025., a HR-BR-40 traži datum izdavanja od 2026., i koriste OIB 12345678901 s
     * neispravnom kontrolnom znamenkom (HR-BR-9, HR-BR-53).
     */
    private static String uskladi(String xml) {
        return xml.replace(">2025-", ">2026-").replace("12345678901", "12345678903");
    }

    static Path putanja(String resurs) {
        try {
            return Path.of(Objects.requireNonNull(Primjeri.class.getResource(resurs), resurs).toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }
}

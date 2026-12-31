package io.github.mmatokovic.fiskalizacija;

import io.github.mmatokovic.fiskalizacija.internal.potpis.PristupKljucu;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.Objects;

/**
 * Privatni ključ i certifikat kojima klijenti potpisuju zahtjeve: Fiskalizacija 2.0 XAdES-B potpisom, 1.0 XMLDSig potpisom
 * i ZKI. Ključ se ne izlaže kroz javni API.
 */
public final class Potpisivac {

    static {
        PristupKljucu.postavi(p -> p.kljuc);
    }

    private final PrivateKey kljuc;
    private final X509Certificate certifikat;

    /** Za ključ iz HSM-a ili vlastitog keystorea; RSA ili EC. */
    public Potpisivac(PrivateKey kljuc, X509Certificate certifikat) {
        this.kljuc = Objects.requireNonNull(kljuc, "kljuc");
        this.certifikat = Objects.requireNonNull(certifikat, "certifikat");
    }

    /**
     * Učitava jedini privatni ključ iz PKCS#12 datoteke kakvu izdaje FINA.
     *
     * @param datoteka PKCS#12 datoteka
     * @param lozinka  lozinka datoteke i ključa
     * @return potpisivač
     * @throws IllegalArgumentException ako se datoteka ne može pročitati ili ne sadrži točno jedan privatni ključ
     */
    public static Potpisivac izP12(Path datoteka, char[] lozinka) {
        return ucitaj(datoteka, lozinka, null);
    }

    /** Odabire privatni ključ po aliasu. Lozinka mora vrijediti za datoteku i odabrani ključ. */
    public static Potpisivac izP12(Path datoteka, char[] lozinka, String alias) {
        return ucitaj(datoteka, lozinka, Objects.requireNonNull(alias, "alias"));
    }

    private static Potpisivac ucitaj(Path datoteka, char[] lozinka, String alias) {
        try (var in = Files.newInputStream(datoteka)) {
            return ucitaj(in, lozinka, alias);
        } catch (IOException e) {
            throw new IllegalArgumentException("Ne mogu pročitati " + datoteka, e);
        }
    }

    /**
     * Učitava jedini privatni ključ iz PKCS#12 sadržaja; tok se ne zatvara.
     *
     * @param in      PKCS#12 sadržaj
     * @param lozinka lozinka sadržaja i ključa
     * @return potpisivač
     * @throws IllegalArgumentException ako sadržaj nije ispravan PKCS#12 ili ne sadrži točno jedan privatni ključ
     */
    public static Potpisivac izP12(InputStream in, char[] lozinka) {
        return ucitaj(in, lozinka, null);
    }

    /** Odabire privatni ključ po aliasu. Tok zatvara pozivatelj. */
    public static Potpisivac izP12(InputStream in, char[] lozinka, String alias) {
        return ucitaj(in, lozinka, Objects.requireNonNull(alias, "alias"));
    }

    private static Potpisivac ucitaj(InputStream in, char[] lozinka, String alias) {
        try {
            var ks = KeyStore.getInstance("PKCS12");
            ks.load(in, lozinka);
            String ime = alias == null ? jediniKljuc(ks) : alias;
            if (ime.isBlank() || !ks.entryInstanceOf(ime, KeyStore.PrivateKeyEntry.class)) {
                throw new IllegalArgumentException("Alias ne označava privatni ključ u PKCS#12");
            }
            return new Potpisivac((PrivateKey) ks.getKey(ime, lozinka), (X509Certificate) ks.getCertificate(ime));
        } catch (GeneralSecurityException | IOException e) {
            throw new IllegalArgumentException("Ne mogu učitati PKCS#12: " + e.getMessage(), e);
        }
    }

    private static String jediniKljuc(KeyStore ks) throws KeyStoreException {
        String odabrani = null;
        for (String alias : Collections.list(ks.aliases())) {
            if (ks.entryInstanceOf(alias, KeyStore.PrivateKeyEntry.class)) {
                if (odabrani != null) {
                    throw new IllegalArgumentException("PKCS#12 sadrži više privatnih ključeva, navedite alias");
                }
                odabrani = alias;
            }
        }
        if (odabrani == null) {
            throw new IllegalArgumentException("PKCS#12 ne sadrži privatni ključ");
        }
        return odabrani;
    }

    public X509Certificate certifikat() {
        return certifikat;
    }

}

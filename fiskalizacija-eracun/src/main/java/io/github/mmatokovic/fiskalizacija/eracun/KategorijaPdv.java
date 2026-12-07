package io.github.mmatokovic.fiskalizacija.eracun;

/** Kategorija PDV-a (UNTDID 5305), kakvu koristi EN 16931. */
public enum KategorijaPdv {
    /** Standardna stopa (25 %, 13 % ili 5 %). */
    S,
    /** Nulta stopa. */
    Z,
    /** Oslobođeno PDV-a ili izdavatelj nije u sustavu PDV-a (npr. paušalni obrt); traži razlog oslobođenja. */
    E,
    /** Prijenos porezne obveze; traži razlog oslobođenja. */
    AE,
    /** Isporuka unutar EU. */
    K,
    /** Izvoz izvan EU. */
    G,
    /** Neoporezivo, izvan opsega PDV-a (HR:O); bez stope. Ne koristi se za izdavatelja koji nije u sustavu PDV-a. */
    O;

    boolean imaStopu() {
        return this != O;
    }

    boolean imaPozitivnuStopu() {
        return this == S;
    }
}

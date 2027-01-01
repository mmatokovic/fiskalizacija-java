package io.github.mmatokovic.fiskalizacija.eracun;

import io.github.mmatokovic.fiskalizacija.internal.eracun.UblValidacija;

/**
 * Validacija eRačuna (UBL 2.1 Invoice ili CreditNote, po želji u StandardBusinessDocument omotnici) prema UBL i HR EXT XSD-u,
 * EN 16931 i HR CIUS pravilima ({@value #VERZIJA_HR_PRAVILA}). Za datume izdavanja od 1. 1. 2027. provode se samo
 * XSD i EN provjere. Bez odgovarajućih HR pravila ishod ne može biti ISPRAVAN.
 */
public final class ERacunValidator {

    public static final String VERZIJA_HR_PRAVILA = "1.0.4";

    private ERacunValidator() {
    }

    public static RezultatValidacije validiraj(byte[] xml) {
        return UblValidacija.validiraj(xml);
    }
}

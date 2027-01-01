package io.github.mmatokovic.fiskalizacija.eracun;

import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.AllowanceChargeType;
import oasis.names.specification.ubl.schema.xsd.commonbasiccomponents_21.AllowanceChargeReasonType;

import java.math.BigDecimal;

record Prilagodba(
        int redak,
        boolean trosak,
        BigDecimal iznos,
        String razlog,
        BigDecimal stopa,
        Naknada vrstaNaknade,
        BigDecimal osnovica,
        BigDecimal postotak) {

    Prilagodba {
        ERacun.obvezan(razlog, "Razlog popusta ili troška");
        iznos = Iznosi.centi(iznos);
        if (iznos.signum() <= 0) {
            throw new IllegalArgumentException("Iznos popusta ili troška mora biti pozitivan");
        }
    }

    enum Naknada {
        N("VAT"), POVNAK("OTH"), PP("LOC"), PPMV("CAR");

        final String shema;

        Naknada(String shema) {
            this.shema = shema;
        }

        String oznaka() {
            return "HR:" + name();
        }
    }

    String opis() {
        return vrstaNaknade == null ? razlog : "#" + vrstaNaknade.oznaka() + "#" + razlog;
    }

    BigDecimal promjena() {
        return trosak ? iznos : iznos.negate();
    }

    KategorijaPdv kategorija() {
        if (vrstaNaknade != null) {
            return KategorijaPdv.E;
        }
        return stopa.signum() == 0 ? KategorijaPdv.Z : KategorijaPdv.S;
    }

    AllowanceChargeType ubl() {
        var prilagodba = new AllowanceChargeType();
        prilagodba.setChargeIndicator(trosak);
        prilagodba.addAllowanceChargeReason(new AllowanceChargeReasonType(opis()));
        prilagodba.setAmount(iznos).setCurrencyID("EUR");
        if (osnovica != null) {
            prilagodba.setBaseAmount(osnovica).setCurrencyID("EUR");
            prilagodba.setMultiplierFactorNumeric(postotak);
        }
        if (redak == 0) {
            var pdv = UblPorezi.kategorija(kategorija(), stopa, vrstaNaknade == null ? null : razlog);
            pdv.setName(vrstaNaknade == null ? UblPorezi.hrStopa(stopa) : vrstaNaknade.oznaka());
            prilagodba.addTaxCategory(pdv);
        }
        return prilagodba;
    }
}

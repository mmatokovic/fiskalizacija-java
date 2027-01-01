package io.github.mmatokovic.fiskalizacija.internal.eracun;

import io.github.mmatokovic.fiskalizacija.eracun.KategorijaPdv;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.AllowanceChargeType;
import oasis.names.specification.ubl.schema.xsd.commonbasiccomponents_21.AllowanceChargeReasonType;

import java.math.BigDecimal;
import java.math.RoundingMode;

public record Prilagodba(
        int redak,
        boolean trosak,
        BigDecimal iznos,
        String razlog,
        BigDecimal stopa,
        Naknada vrstaNaknade,
        BigDecimal osnovica,
        BigDecimal postotak) {

    public Prilagodba {
        if (razlog == null || razlog.isBlank()) {
            throw new IllegalArgumentException("Nedostaje razlog popusta ili troška");
        }
        iznos = centi(iznos);
        if (iznos.signum() <= 0) {
            throw new IllegalArgumentException("Iznos popusta ili troška mora biti pozitivan");
        }
    }

    public static BigDecimal centi(BigDecimal iznos) {
        try {
            return iznos.setScale(2, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("Iznos smije imati najviše dvije decimale: " + iznos.toPlainString(), e);
        }
    }

    public enum Naknada {
        N("VAT"), POVNAK("OTH"), PP("LOC"), PPMV("CAR");

        final String shema;

        Naknada(String shema) {
            this.shema = shema;
        }

        public String oznaka() {
            return "HR:" + name();
        }
    }

    public String opis() {
        return vrstaNaknade == null ? razlog : "#" + vrstaNaknade.oznaka() + "#" + razlog;
    }

    public BigDecimal promjena() {
        return trosak ? iznos : iznos.negate();
    }

    public KategorijaPdv kategorija() {
        if (vrstaNaknade != null) {
            return KategorijaPdv.E;
        }
        return stopa.signum() == 0 ? KategorijaPdv.Z : KategorijaPdv.S;
    }

    public AllowanceChargeType ubl() {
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

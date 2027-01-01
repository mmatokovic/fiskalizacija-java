package io.github.mmatokovic.fiskalizacija.internal.eracun;

import io.github.mmatokovic.fiskalizacija.eracun.StavkaRacuna;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.CommodityClassificationType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.InvoiceLineType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.ItemType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.PriceType;

import java.math.BigDecimal;
import java.util.List;

public final class UblStavke {

    private UblStavke() {
    }

    public static InvoiceLineType stavka(int broj, StavkaRacuna s, String oznaka, String razlog,
            BigDecimal neto, List<Prilagodba> prilagodbe) {
        var stavka = new InvoiceLineType();
        stavka.setID(Integer.toString(broj));
        stavka.setInvoicedQuantity(s.kolicina()).setUnitCode(s.jedinicaMjere());
        stavka.setLineExtensionAmount(neto).setCurrencyID("EUR");
        prilagodbe.stream().filter(p -> p.redak() == broj).forEach(p -> stavka.addAllowanceCharge(p.ubl()));

        var artikl = new ItemType();
        artikl.setName(s.naziv());
        if (s.kpd() != null) {
            var klasifikacija = new CommodityClassificationType();
            klasifikacija.setItemClassificationCode(s.kpd()).setListID("CG");
            artikl.addCommodityClassification(klasifikacija);
        }
        var kategorija = UblPorezi.kategorija(s.kategorija(), s.stopa(), razlog);
        kategorija.setName(oznaka);
        artikl.addClassifiedTaxCategory(kategorija);
        stavka.setItem(artikl);

        var cijena = new PriceType();
        cijena.setPriceAmount(s.cijena()).setCurrencyID("EUR");
        cijena.setBaseQuantity(s.osnovnaKolicina()).setUnitCode(s.jedinicaMjere());
        stavka.setPrice(cijena);
        return stavka;
    }
}

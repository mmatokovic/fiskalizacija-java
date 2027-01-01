package io.github.mmatokovic.fiskalizacija.internal.eracun;

import com.helger.hrubl.HrUblMarshaller;
import hr.gov.mfin.schema.xsd.hrextensionaggregatecomponents_1.HRFISK20DataType;
import hr.gov.mfin.schema.xsd.hrextensionaggregatecomponents_1.HRMonetaryTotalType;
import hr.gov.mfin.schema.xsd.hrextensionaggregatecomponents_1.HRObracunPDVPoNaplatiType;
import hr.gov.mfin.schema.xsd.hrextensionaggregatecomponents_1.HRTaxCategoryType;
import hr.gov.mfin.schema.xsd.hrextensionaggregatecomponents_1.HRTaxSchemeType;
import hr.gov.mfin.schema.xsd.hrextensionaggregatecomponents_1.HRTaxSubtotalType;
import hr.gov.mfin.schema.xsd.hrextensionaggregatecomponents_1.HRTaxTotalType;
import hr.gov.mfin.schema.xsd.hrextensionaggregatecomponents_1.OutOfScopeOfVATAmountType;
import io.github.mmatokovic.fiskalizacija.eracun.Iznosi;
import io.github.mmatokovic.fiskalizacija.eracun.KategorijaPdv;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.MonetaryTotalType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.TaxCategoryType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.TaxSchemeType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.TaxSubtotalType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.TaxTotalType;
import oasis.names.specification.ubl.schema.xsd.commonbasiccomponents_21.IDType;
import oasis.names.specification.ubl.schema.xsd.commonbasiccomponents_21.NameType;
import oasis.names.specification.ubl.schema.xsd.commonbasiccomponents_21.TaxExclusiveAmountType;
import oasis.names.specification.ubl.schema.xsd.commonbasiccomponents_21.TaxExemptionReasonType;
import oasis.names.specification.ubl.schema.xsd.commonbasiccomponents_21.TaxableAmountType;
import oasis.names.specification.ubl.schema.xsd.commonextensioncomponents_21.ExtensionContentType;
import oasis.names.specification.ubl.schema.xsd.commonextensioncomponents_21.UBLExtensionType;
import oasis.names.specification.ubl.schema.xsd.commonextensioncomponents_21.UBLExtensionsType;
import oasis.names.specification.ubl.schema.xsd.invoice_21.InvoiceType;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public final class UblPorezi {

    private static final Set<BigDecimal> STOPE = Set.of(BigDecimal.valueOf(5), BigDecimal.valueOf(13), BigDecimal.valueOf(25));

    private final List<Prilagodba> prilagodbe;
    private final List<Prilagodba> naknade = new ArrayList<>();

    public UblPorezi(List<Prilagodba> prilagodbe, Prilagodba naknada) {
        this.prilagodbe = prilagodbe;
        prilagodbe.stream().filter(p -> p.vrstaNaknade() != null).forEach(naknade::add);
        if (naknada != null) {
            naknade.add(naknada);
        }
    }

    public void dodaj(InvoiceType dokument, Iznosi iznosi, String razlog, boolean poNaplati) {
        dokument.addTaxTotal(pdv(iznosi, razlog));
        dokument.setLegalMonetaryTotal(ukupno(iznosi));
        boolean oslobodenje = iznosi.pdvPoStopama().stream().anyMatch(p -> p.kategorija() == KategorijaPdv.E);
        if (oslobodenje || poNaplati) {
            var podaci = new HRFISK20DataType();
            if (oslobodenje) {
                dodajRasclambu(podaci, dokument);
            }
            if (poNaplati) {
                var obracun = new HRObracunPDVPoNaplatiType();
                obracun.setValue("Obračun po naplaćenoj naknadi");
                podaci.setHRObracunPDVPoNaplati(obracun);
            }
            dokument.setUBLExtensions(prosirenje(podaci));
        }
    }

    public static String hrStopa(BigDecimal stopa) {
        if (stopa.signum() == 0) {
            return "HR:Z";
        }
        if (STOPE.contains(stopa.stripTrailingZeros())) {
            return "HR:PDV" + stopa.intValueExact();
        }
        throw new IllegalArgumentException("Podržane su kategorije S (5, 13 i 25 %) i Z (0 %)");
    }

    static TaxSchemeType shema(String oznaka) {
        var shema = new TaxSchemeType();
        shema.setID(oznaka);
        return shema;
    }

    static TaxCategoryType kategorija(KategorijaPdv oznaka, BigDecimal stopa, String razlog) {
        var kategorija = new TaxCategoryType();
        kategorija.setID(oznaka.name());
        if (stopa != null) {
            kategorija.setPercent(stopa);
        }
        if (razlog != null) {
            kategorija.addTaxExemptionReason(new TaxExemptionReasonType(razlog));
        }
        kategorija.setTaxScheme(shema("VAT"));
        return kategorija;
    }

    private TaxTotalType pdv(Iznosi iznosi, String razlog) {
        var pdv = new TaxTotalType();
        pdv.setTaxAmount(iznosi.pdv()).setCurrencyID("EUR");
        for (var p : iznosi.pdvPoStopama()) {
            var dio = new TaxSubtotalType();
            dio.setTaxableAmount(p.osnovica()).setCurrencyID("EUR");
            dio.setTaxAmount(p.iznos()).setCurrencyID("EUR");
            boolean posebna = !naknade.isEmpty() && p.kategorija() == KategorijaPdv.E;
            String opis = posebna ? naknade.stream().map(Prilagodba::opis).distinct().collect(Collectors.joining(" ")) : razlog;
            dio.setTaxCategory(kategorija(p.kategorija(), p.stopa(), opis));
            pdv.addTaxSubtotal(dio);
        }
        return pdv;
    }

    private void dodajRasclambu(HRFISK20DataType podaci, InvoiceType dokument) {
        var pdv = dokument.getTaxTotal().getFirst();
        var hrPdv = new HRTaxTotalType();
        hrPdv.setTaxAmount(pdv.getTaxAmount());
        for (var dio : pdv.getTaxSubtotal()) {
            var kategorija = dio.getTaxCategory();
            if (!naknade.isEmpty() && "E".equals(kategorija.getIDValue())) {
                var iznosi = new LinkedHashMap<Prilagodba.Naknada, BigDecimal>();
                naknade.forEach(n -> iznosi.merge(n.vrstaNaknade(), n.iznos(), BigDecimal::add));
                iznosi.forEach((vrsta, iznos) -> hrPdv.addHRTaxSubtotal(hrDio(dio, vrsta, iznos)));
            } else {
                hrPdv.addHRTaxSubtotal(hrDio(dio, null, dio.getTaxableAmountValue()));
            }
        }

        var neoporezivo = new OutOfScopeOfVATAmountType();
        neoporezivo.setValue(naknade.stream().map(Prilagodba::iznos).reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add));
        neoporezivo.setCurrencyID("EUR");
        var osnovica = new TaxExclusiveAmountType();
        osnovica.setValue(dokument.getLegalMonetaryTotal().getTaxExclusiveAmountValue().subtract(neoporezivo.getValue()));
        osnovica.setCurrencyID("EUR");
        var ukupno = new HRMonetaryTotalType();
        ukupno.setTaxExclusiveAmount(osnovica);
        ukupno.setOutOfScopeOfVATAmount(neoporezivo);
        podaci.setHRTaxTotal(hrPdv);
        podaci.setHRLegalMonetaryTotal(ukupno);
    }

    private static HRTaxSubtotalType hrDio(TaxSubtotalType dio, Prilagodba.Naknada vrsta, BigDecimal iznos) {
        var kategorija = dio.getTaxCategory();
        var shema = new HRTaxSchemeType();
        var hrKategorija = new HRTaxCategoryType();
        if (vrsta != null) {
            shema.setID(new IDType(vrsta.shema));
            hrKategorija.setID(new IDType("O"));
            hrKategorija.setName(new NameType(vrsta.oznaka()));
        } else {
            shema.setID(kategorija.getTaxScheme().getID());
            hrKategorija.setID(kategorija.getID());
            hrKategorija.setName(new NameType("E".equals(kategorija.getIDValue())
                    ? "HR:E" : hrStopa(kategorija.getPercentValue())));
            hrKategorija.setTaxExemptionReason(kategorija.getTaxExemptionReason());
        }
        hrKategorija.setPercent(kategorija.getPercent());
        hrKategorija.setHRTaxScheme(shema);
        var hrDio = new HRTaxSubtotalType();
        var osnovica = new TaxableAmountType();
        osnovica.setValue(iznos);
        osnovica.setCurrencyID("EUR");
        hrDio.setTaxableAmount(osnovica);
        hrDio.setTaxAmount(dio.getTaxAmount());
        hrDio.setHRTaxCategory(hrKategorija);
        return hrDio;
    }

    private static UBLExtensionsType prosirenje(HRFISK20DataType podaci) {
        var xml = HrUblMarshaller.hrExtension().getAsDocument(podaci);
        if (xml == null) {
            throw new IllegalStateException("Serijalizacija proširenja HRFISK20Data nije uspjela");
        }
        var sadrzaj = new ExtensionContentType();
        sadrzaj.setAny(xml.getDocumentElement());
        var prosirenje = new UBLExtensionType();
        prosirenje.setExtensionContent(sadrzaj);
        var prosirenja = new UBLExtensionsType();
        prosirenja.addUBLExtension(prosirenje);
        return prosirenja;
    }

    private MonetaryTotalType ukupno(Iznosi iznosi) {
        var ukupno = new MonetaryTotalType();
        var popust = BigDecimal.ZERO;
        var trosak = BigDecimal.ZERO;
        for (var p : prilagodbe) {
            if (p.redak() == 0) {
                if (p.trosak()) {
                    trosak = trosak.add(p.iznos());
                } else {
                    popust = popust.add(p.iznos());
                }
            }
        }
        if (popust.signum() != 0) {
            ukupno.setAllowanceTotalAmount(popust).setCurrencyID("EUR");
        }
        if (trosak.signum() != 0) {
            ukupno.setChargeTotalAmount(trosak).setCurrencyID("EUR");
        }
        ukupno.setLineExtensionAmount(iznosi.zbrojNeto()).setCurrencyID("EUR");
        ukupno.setTaxExclusiveAmount(iznosi.iznosBezPdv()).setCurrencyID("EUR");
        ukupno.setTaxInclusiveAmount(iznosi.iznosSPdv()).setCurrencyID("EUR");
        if (iznosi.placeniIznos().signum() != 0) {
            ukupno.setPrepaidAmount(iznosi.placeniIznos()).setCurrencyID("EUR");
        }
        ukupno.setPayableAmount(iznosi.zaPlacanje()).setCurrencyID("EUR");
        return ukupno;
    }
}

package io.github.mmatokovic.fiskalizacija.eracun;

import com.helger.ubl21.UBL21Marshaller;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.AddressType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.CommodityClassificationType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.ContactType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.CountryType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.CustomerPartyType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.DeliveryType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.FinancialAccountType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.InvoiceLineType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.ItemType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.MonetaryTotalType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.PartyLegalEntityType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.PartyTaxSchemeType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.PartyType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.PaymentMeansType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.PriceType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.SupplierPartyType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.TaxCategoryType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.TaxSchemeType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.TaxSubtotalType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.TaxTotalType;
import oasis.names.specification.ubl.schema.xsd.commonbasiccomponents_21.InstructionNoteType;
import oasis.names.specification.ubl.schema.xsd.commonbasiccomponents_21.PaymentIDType;
import oasis.names.specification.ubl.schema.xsd.invoice_21.InvoiceType;

import java.math.BigDecimal;
import java.util.Set;

public final class UblGenerator {

    private static final Set<BigDecimal> STOPE = Set.of(BigDecimal.valueOf(5), BigDecimal.valueOf(13), BigDecimal.valueOf(25));
    private static final String PROFIL = "urn:cen.eu:en16931:2017#compliant#urn:mfin.gov.hr:cius-2025:1.0"
            + "#conformant#urn:mfin.gov.hr:ext-2025:1.0";

    private UblGenerator() {
    }

    /**
     * Nepotpisani UBL 2.1 Invoice u UTF-8 za stope PDV-a 5, 13 i 25 %.
     * Poslovna pravila provjerite zasebno s {@link ERacunValidator#validiraj(byte[])}.
     */
    public static byte[] generiraj(ERacun racun) {
        var iznosi = Iznosi.izracunaj(racun.stavke(), null);
        var dokument = new InvoiceType();
        dokument.setCustomizationID(PROFIL);
        dokument.setProfileID("P1");
        dokument.setID(racun.broj());
        dokument.setIssueDate(racun.datumIzdavanja());
        dokument.setIssueTime(racun.vrijemeIzdavanja().withNano(0));
        dokument.setDueDate(racun.datumDospijeca());
        dokument.setInvoiceTypeCode("380");
        dokument.setDocumentCurrencyCode("EUR");

        var kontakt = new ContactType();
        kontakt.setID(racun.operater().oib());
        kontakt.setName(racun.operater().oznaka());
        var izdavatelj = new SupplierPartyType();
        izdavatelj.setParty(stranka(racun.izdavatelj()));
        izdavatelj.setSellerContact(kontakt);
        dokument.setAccountingSupplierParty(izdavatelj);
        var primatelj = new CustomerPartyType();
        primatelj.setParty(stranka(racun.primatelj()));
        dokument.setAccountingCustomerParty(primatelj);

        if (racun.datumIsporuke() != null) {
            var isporuka = new DeliveryType();
            isporuka.setActualDeliveryDate(racun.datumIsporuke());
            dokument.addDelivery(isporuka);
        }
        dokument.addPaymentMeans(placanje(racun.placanje()));
        int redniBroj = 1;
        for (var stavka : racun.stavke()) {
            dokument.addInvoiceLine(stavka(redniBroj++, stavka));
        }
        dokument.addTaxTotal(pdv(iznosi));
        dokument.setLegalMonetaryTotal(ukupno(iznosi));

        byte[] xml = UBL21Marshaller.invoice().getAsBytes(dokument);
        if (xml == null) {
            throw new IllegalStateException("Serijalizacija UBL računa nije uspjela");
        }
        return xml;
    }

    private static PartyType stranka(ERacun.Stranka s) {
        var stranka = new PartyType();
        stranka.setEndpointID(s.oib()).setSchemeID("9934");
        var adresa = new AddressType();
        adresa.setStreetName(s.ulica());
        adresa.setCityName(s.mjesto());
        adresa.setPostalZone(s.postanskiBroj());
        var drzava = new CountryType();
        drzava.setIdentificationCode("HR");
        adresa.setCountry(drzava);
        stranka.setPostalAddress(adresa);

        var porez = new PartyTaxSchemeType();
        porez.setCompanyID("HR" + s.oib());
        porez.setTaxScheme(shema());
        stranka.addPartyTaxScheme(porez);
        var subjekt = new PartyLegalEntityType();
        subjekt.setRegistrationName(s.naziv());
        if (s.pravniPodaci() != null) {
            subjekt.setCompanyLegalForm(s.pravniPodaci());
        }
        stranka.addPartyLegalEntity(subjekt);
        return stranka;
    }

    private static PaymentMeansType placanje(ERacun.Placanje p) {
        var placanje = new PaymentMeansType();
        placanje.setPaymentMeansCode("30");
        if (p.opis() != null) {
            placanje.addInstructionNote(new InstructionNoteType(p.opis()));
        }
        if (p.pozivNaBroj() != null) {
            placanje.addPaymentID(new PaymentIDType(p.pozivNaBroj()));
        }
        var racun = new FinancialAccountType();
        racun.setID(p.iban());
        placanje.setPayeeFinancialAccount(racun);
        return placanje;
    }

    private static InvoiceLineType stavka(int broj, StavkaRacuna s) {
        ERacun.obvezan(s.naziv(), "Naziv stavke");
        ERacun.obvezan(s.jedinicaMjere(), "Jedinica mjere");
        ERacun.obvezan(s.kpd(), "KPD");
        if (s.kategorija() != KategorijaPdv.S || !STOPE.contains(s.stopa().stripTrailingZeros())) {
            throw new IllegalArgumentException("Podržana je samo kategorija S sa stopom 5, 13 ili 25 %");
        }
        var stavka = new InvoiceLineType();
        stavka.setID(Integer.toString(broj));
        stavka.setInvoicedQuantity(s.kolicina()).setUnitCode(s.jedinicaMjere());
        stavka.setLineExtensionAmount(s.neto()).setCurrencyID("EUR");

        var artikl = new ItemType();
        artikl.setName(s.naziv());
        var klasifikacija = new CommodityClassificationType();
        klasifikacija.setItemClassificationCode(s.kpd()).setListID("CG");
        artikl.addCommodityClassification(klasifikacija);
        var kategorija = kategorija(s.stopa());
        kategorija.setName("HR:PDV" + s.stopa().intValueExact());
        artikl.addClassifiedTaxCategory(kategorija);
        stavka.setItem(artikl);

        var cijena = new PriceType();
        cijena.setPriceAmount(s.cijena()).setCurrencyID("EUR");
        cijena.setBaseQuantity(s.osnovnaKolicina()).setUnitCode(s.jedinicaMjere());
        stavka.setPrice(cijena);
        return stavka;
    }

    private static TaxSchemeType shema() {
        var shema = new TaxSchemeType();
        shema.setID("VAT");
        return shema;
    }

    private static TaxCategoryType kategorija(BigDecimal stopa) {
        var kategorija = new TaxCategoryType();
        kategorija.setID("S");
        kategorija.setPercent(stopa);
        kategorija.setTaxScheme(shema());
        return kategorija;
    }

    private static TaxTotalType pdv(Iznosi iznosi) {
        var pdv = new TaxTotalType();
        pdv.setTaxAmount(iznosi.pdv()).setCurrencyID("EUR");
        for (var p : iznosi.pdvPoStopama()) {
            var dio = new TaxSubtotalType();
            dio.setTaxableAmount(p.osnovica()).setCurrencyID("EUR");
            dio.setTaxAmount(p.iznos()).setCurrencyID("EUR");
            dio.setTaxCategory(kategorija(p.stopa()));
            pdv.addTaxSubtotal(dio);
        }
        return pdv;
    }

    private static MonetaryTotalType ukupno(Iznosi iznosi) {
        var ukupno = new MonetaryTotalType();
        ukupno.setLineExtensionAmount(iznosi.zbrojNeto()).setCurrencyID("EUR");
        ukupno.setTaxExclusiveAmount(iznosi.iznosBezPdv()).setCurrencyID("EUR");
        ukupno.setTaxInclusiveAmount(iznosi.iznosSPdv()).setCurrencyID("EUR");
        ukupno.setPayableAmount(iznosi.zaPlacanje()).setCurrencyID("EUR");
        return ukupno;
    }
}

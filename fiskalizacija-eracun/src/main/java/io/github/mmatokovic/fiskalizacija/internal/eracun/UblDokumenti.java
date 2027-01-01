package io.github.mmatokovic.fiskalizacija.internal.eracun;

import io.github.mmatokovic.fiskalizacija.eracun.ERacun;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.AddressType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.ContactType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.CountryType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.CreditNoteLineType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.CustomerPartyType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.FinancialAccountType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.PartyIdentificationType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.PartyLegalEntityType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.PartyNameType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.PartyTaxSchemeType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.PartyType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.PaymentMeansType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.SupplierPartyType;
import oasis.names.specification.ubl.schema.xsd.commonbasiccomponents_21.InstructionNoteType;
import oasis.names.specification.ubl.schema.xsd.commonbasiccomponents_21.PaymentIDType;
import oasis.names.specification.ubl.schema.xsd.creditnote_21.CreditNoteType;
import oasis.names.specification.ubl.schema.xsd.invoice_21.InvoiceType;



public final class UblDokumenti {

    private UblDokumenti() {
    }

    public static void stranke(InvoiceType dokument, ERacun racun, boolean izdavateljIzvanPdv,
            boolean neoporezivo, String sifraJedinice, String nazivJedinice) {
        var kontakt = new ContactType();
        kontakt.setID(racun.operater().oib());
        kontakt.setName(racun.operater().oznaka());
        var izdavatelj = new SupplierPartyType();
        izdavatelj.setParty(stranka(racun.izdavatelj(), izdavateljIzvanPdv, neoporezivo));
        izdavatelj.setSellerContact(kontakt);
        dokument.setAccountingSupplierParty(izdavatelj);
        var primatelj = new CustomerPartyType();
        primatelj.setParty(stranka(racun.primatelj(), false, neoporezivo));
        if (sifraJedinice != null) {
            var id = new PartyIdentificationType();
            id.setID("9934:" + racun.primatelj().oib() + "::HR99:" + sifraJedinice);
            primatelj.getParty().addPartyIdentification(id);
            var naziv = new PartyNameType();
            naziv.setName(nazivJedinice);
            primatelj.getParty().addPartyName(naziv);
        }
        dokument.setAccountingCustomerParty(primatelj);
    }

    private static PartyType stranka(ERacun.Stranka s, boolean izvanPdv, boolean neoporezivo) {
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

        if (!neoporezivo) {
            var porez = new PartyTaxSchemeType();
            porez.setCompanyID(izvanPdv ? s.oib() : "HR" + s.oib());
            porez.setTaxScheme(UblPorezi.shema(izvanPdv ? "FRE" : "VAT"));
            stranka.addPartyTaxScheme(porez);
        }
        var subjekt = new PartyLegalEntityType();
        subjekt.setRegistrationName(s.naziv());
        if (izvanPdv || neoporezivo) {
            subjekt.setCompanyID(s.oib());
        }
        if (s.pravniPodaci() != null) {
            subjekt.setCompanyLegalForm(s.pravniPodaci());
        }
        stranka.addPartyLegalEntity(subjekt);
        return stranka;
    }

    public static PaymentMeansType placanje(ERacun.Placanje p) {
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

    public static CreditNoteType odobrenjeIz(InvoiceType d) {
        var o = new CreditNoteType();
        o.setCustomizationID(d.getCustomizationID());
        o.setProfileID(d.getProfileID());
        o.setID(d.getID());
        o.setIssueDate(d.getIssueDate());
        o.setIssueTime(d.getIssueTime());
        o.setCreditNoteTypeCode(d.getInvoiceTypeCodeValue());
        o.setDocumentCurrencyCode(d.getDocumentCurrencyCode());
        o.setOrderReference(d.getOrderReference());
        o.setBillingReference(d.getBillingReference());
        o.setAccountingSupplierParty(d.getAccountingSupplierParty());
        o.setAccountingCustomerParty(d.getAccountingCustomerParty());
        o.setDelivery(d.getDelivery());
        o.setPaymentMeans(d.getPaymentMeans());
        if (d.getDueDate() != null) {
            o.getPaymentMeans().getFirst().setPaymentDueDate(d.getDueDate().getValue());
        }
        o.setTaxTotal(d.getTaxTotal());
        o.setLegalMonetaryTotal(d.getLegalMonetaryTotal());
        o.setUBLExtensions(d.getUBLExtensions());
        o.setAllowanceCharge(d.getAllowanceCharge());
        o.setAdditionalDocumentReference(d.getAdditionalDocumentReference());
        o.setInvoicePeriod(d.getInvoicePeriod());
        o.setContractDocumentReference(d.getContractDocumentReference());
        for (var s : d.getInvoiceLine()) {
            var redak = new CreditNoteLineType();
            redak.setID(s.getID());
            var kolicina = s.getInvoicedQuantity();
            redak.setCreditedQuantity(kolicina.getValue()).setUnitCode(kolicina.getUnitCode());
            redak.setLineExtensionAmount(s.getLineExtensionAmount());
            redak.setItem(s.getItem());
            redak.setPrice(s.getPrice());
            redak.setAllowanceCharge(s.getAllowanceCharge());
            o.addCreditNoteLine(redak);
        }
        return o;
    }
}

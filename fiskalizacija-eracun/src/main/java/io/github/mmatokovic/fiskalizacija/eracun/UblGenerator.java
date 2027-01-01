package io.github.mmatokovic.fiskalizacija.eracun;

import com.helger.hrubl.HrUblMarshaller;
import hr.gov.mfin.schema.xsd.hrextensionaggregatecomponents_1.HRFISK20DataType;
import hr.gov.mfin.schema.xsd.hrextensionaggregatecomponents_1.HRMonetaryTotalType;
import hr.gov.mfin.schema.xsd.hrextensionaggregatecomponents_1.HRTaxCategoryType;
import hr.gov.mfin.schema.xsd.hrextensionaggregatecomponents_1.HRTaxSchemeType;
import hr.gov.mfin.schema.xsd.hrextensionaggregatecomponents_1.HRTaxSubtotalType;
import hr.gov.mfin.schema.xsd.hrextensionaggregatecomponents_1.HRTaxTotalType;
import hr.gov.mfin.schema.xsd.hrextensionaggregatecomponents_1.OutOfScopeOfVATAmountType;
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
import oasis.names.specification.ubl.schema.xsd.commonbasiccomponents_21.NameType;
import oasis.names.specification.ubl.schema.xsd.commonbasiccomponents_21.PaymentIDType;
import oasis.names.specification.ubl.schema.xsd.commonbasiccomponents_21.TaxExemptionReasonType;
import oasis.names.specification.ubl.schema.xsd.commonextensioncomponents_21.ExtensionContentType;
import oasis.names.specification.ubl.schema.xsd.commonextensioncomponents_21.UBLExtensionType;
import oasis.names.specification.ubl.schema.xsd.commonextensioncomponents_21.UBLExtensionsType;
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
     * Nepotpisani UBL 2.1 Invoice u UTF-8 za kategorije S (5, 13 i 25 %) i Z (0 %).
     * Poslovna pravila provjerite zasebno s {@link ERacunValidator#validiraj(byte[])}.
     */
    public static byte[] generiraj(ERacun racun) {
        return izradi(racun, false, null);
    }

    /**
     * Izdavatelj u sustavu PDV-a (VAT) s oslobođenom isporukom.
     * Sve stavke moraju biti kategorije E s istim razlogom oslobođenja (BT-120).
     */
    public static byte[] generirajOslobodeniRacun(ERacun racun, String razlogOslobodenja) {
        ERacun.obvezan(razlogOslobodenja, "Razlog oslobođenja");
        return izradi(racun, false, razlogOslobodenja);
    }

    /**
     * Izdavatelj izvan sustava PDV-a (FRE). Sve stavke moraju biti kategorije E
     * s istim razlogom oslobođenja (BT-120).
     */
    public static byte[] generirajZaIzdavateljaIzvanPdv(ERacun racun, String razlogOslobodenja) {
        ERacun.obvezan(razlogOslobodenja, "Razlog oslobođenja");
        return izradi(racun, true, razlogOslobodenja);
    }

    private static byte[] izradi(ERacun racun, boolean izdavateljIzvanPdv, String razlog) {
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
        izdavatelj.setParty(stranka(racun.izdavatelj(), izdavateljIzvanPdv));
        izdavatelj.setSellerContact(kontakt);
        dokument.setAccountingSupplierParty(izdavatelj);
        var primatelj = new CustomerPartyType();
        primatelj.setParty(stranka(racun.primatelj(), false));
        dokument.setAccountingCustomerParty(primatelj);

        if (racun.datumIsporuke() != null) {
            var isporuka = new DeliveryType();
            isporuka.setActualDeliveryDate(racun.datumIsporuke());
            dokument.addDelivery(isporuka);
        }
        dokument.addPaymentMeans(placanje(racun.placanje()));
        int redniBroj = 1;
        for (var stavka : racun.stavke()) {
            dokument.addInvoiceLine(stavka(redniBroj++, stavka, razlog));
        }
        dokument.addTaxTotal(pdv(iznosi, razlog));
        dokument.setLegalMonetaryTotal(ukupno(iznosi));
        if (razlog != null) {
            dokument.setUBLExtensions(prosirenjeOslobodenja(dokument));
        }

        byte[] xml = HrUblMarshaller.invoice().getAsBytes(dokument);
        if (xml == null) {
            throw new IllegalStateException("Serijalizacija UBL računa nije uspjela");
        }
        return xml;
    }

    private static PartyType stranka(ERacun.Stranka s, boolean izvanPdv) {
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
        porez.setCompanyID(izvanPdv ? s.oib() : "HR" + s.oib());
        porez.setTaxScheme(shema(izvanPdv ? "FRE" : "VAT"));
        stranka.addPartyTaxScheme(porez);
        var subjekt = new PartyLegalEntityType();
        subjekt.setRegistrationName(s.naziv());
        if (izvanPdv) {
            subjekt.setCompanyID(s.oib());
        }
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

    private static InvoiceLineType stavka(int broj, StavkaRacuna s, String razlog) {
        ERacun.obvezan(s.naziv(), "Naziv stavke");
        ERacun.obvezan(s.jedinicaMjere(), "Jedinica mjere");
        ERacun.obvezan(s.kpd(), "KPD");
        String oznaka = hrOznaka(s, razlog);
        var stavka = new InvoiceLineType();
        stavka.setID(Integer.toString(broj));
        stavka.setInvoicedQuantity(s.kolicina()).setUnitCode(s.jedinicaMjere());
        stavka.setLineExtensionAmount(s.neto()).setCurrencyID("EUR");

        var artikl = new ItemType();
        artikl.setName(s.naziv());
        var klasifikacija = new CommodityClassificationType();
        klasifikacija.setItemClassificationCode(s.kpd()).setListID("CG");
        artikl.addCommodityClassification(klasifikacija);
        var kategorija = kategorija(s.kategorija(), s.stopa(), razlog);
        kategorija.setName(oznaka);
        artikl.addClassifiedTaxCategory(kategorija);
        stavka.setItem(artikl);

        var cijena = new PriceType();
        cijena.setPriceAmount(s.cijena()).setCurrencyID("EUR");
        cijena.setBaseQuantity(s.osnovnaKolicina()).setUnitCode(s.jedinicaMjere());
        stavka.setPrice(cijena);
        return stavka;
    }

    private static String hrOznaka(StavkaRacuna stavka, String razlog) {
        if (razlog != null) {
            if (stavka.kategorija() != KategorijaPdv.E) {
                throw new IllegalArgumentException("Oslobođenje od PDV-a zahtijeva kategoriju E na svim stavkama");
            }
            return "HR:E";
        }
        if (stavka.kategorija() == KategorijaPdv.Z) {
            return "HR:Z";
        }
        if (stavka.kategorija() == KategorijaPdv.S && STOPE.contains(stavka.stopa().stripTrailingZeros())) {
            return "HR:PDV" + stavka.stopa().intValueExact();
        }
        throw new IllegalArgumentException("Podržane su kategorije S (5, 13 i 25 %) i Z (0 %)");
    }

    private static TaxSchemeType shema(String oznaka) {
        var shema = new TaxSchemeType();
        shema.setID(oznaka);
        return shema;
    }

    private static TaxCategoryType kategorija(KategorijaPdv oznaka, BigDecimal stopa, String razlog) {
        var kategorija = new TaxCategoryType();
        kategorija.setID(oznaka.name());
        kategorija.setPercent(stopa);
        if (razlog != null) {
            kategorija.addTaxExemptionReason(new TaxExemptionReasonType(razlog));
        }
        kategorija.setTaxScheme(shema("VAT"));
        return kategorija;
    }

    private static TaxTotalType pdv(Iznosi iznosi, String razlog) {
        var pdv = new TaxTotalType();
        pdv.setTaxAmount(iznosi.pdv()).setCurrencyID("EUR");
        for (var p : iznosi.pdvPoStopama()) {
            var dio = new TaxSubtotalType();
            dio.setTaxableAmount(p.osnovica()).setCurrencyID("EUR");
            dio.setTaxAmount(p.iznos()).setCurrencyID("EUR");
            dio.setTaxCategory(kategorija(p.kategorija(), p.stopa(), razlog));
            pdv.addTaxSubtotal(dio);
        }
        return pdv;
    }

    private static UBLExtensionsType prosirenjeOslobodenja(InvoiceType dokument) {
        var pdv = dokument.getTaxTotal().getFirst();
        var dio = pdv.getTaxSubtotal().getFirst();
        var kategorija = dio.getTaxCategory();
        var shema = new HRTaxSchemeType();
        shema.setID(kategorija.getTaxScheme().getID());
        var hrKategorija = new HRTaxCategoryType();
        hrKategorija.setID(kategorija.getID());
        hrKategorija.setName(new NameType("HR:E"));
        hrKategorija.setPercent(kategorija.getPercent());
        hrKategorija.setTaxExemptionReason(kategorija.getTaxExemptionReason());
        hrKategorija.setHRTaxScheme(shema);

        var hrDio = new HRTaxSubtotalType();
        hrDio.setTaxableAmount(dio.getTaxableAmount());
        hrDio.setTaxAmount(dio.getTaxAmount());
        hrDio.setHRTaxCategory(hrKategorija);
        var hrPdv = new HRTaxTotalType();
        hrPdv.setTaxAmount(pdv.getTaxAmount());
        hrPdv.addHRTaxSubtotal(hrDio);

        var neoporezivo = new OutOfScopeOfVATAmountType();
        neoporezivo.setValue(BigDecimal.ZERO.setScale(2));
        neoporezivo.setCurrencyID("EUR");
        var ukupno = new HRMonetaryTotalType();
        ukupno.setTaxExclusiveAmount(dokument.getLegalMonetaryTotal().getTaxExclusiveAmount());
        ukupno.setOutOfScopeOfVATAmount(neoporezivo);
        var podaci = new HRFISK20DataType();
        podaci.setHRTaxTotal(hrPdv);
        podaci.setHRLegalMonetaryTotal(ukupno);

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

    private static MonetaryTotalType ukupno(Iznosi iznosi) {
        var ukupno = new MonetaryTotalType();
        ukupno.setLineExtensionAmount(iznosi.zbrojNeto()).setCurrencyID("EUR");
        ukupno.setTaxExclusiveAmount(iznosi.iznosBezPdv()).setCurrencyID("EUR");
        ukupno.setTaxInclusiveAmount(iznosi.iznosSPdv()).setCurrencyID("EUR");
        ukupno.setPayableAmount(iznosi.zaPlacanje()).setCurrencyID("EUR");
        return ukupno;
    }
}

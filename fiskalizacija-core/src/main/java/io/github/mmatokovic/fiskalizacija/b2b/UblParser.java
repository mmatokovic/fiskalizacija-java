package io.github.mmatokovic.fiskalizacija.b2b;

import io.github.mmatokovic.fiskalizacija.NeispravanZahtjevException;
import io.github.mmatokovic.fiskalizacija.Oib;
import io.github.mmatokovic.fiskalizacija.internal.xml.Xml;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import javax.xml.XMLConstants;
import javax.xml.namespace.NamespaceContext;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Čita UBL 2.1 {@code Invoice} ili {@code CreditNote} (HR CIUS) u {@link Racun}.
 * Dokument smije biti omotan u StandardBusinessDocument. Oznake BT/HR-BT u porukama o greškama
 * odgovaraju poslovnim pojmovima iz specifikacije eRačuna.
 */
public final class UblParser {

    private static final String NS_INVOICE = "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2";
    private static final String NS_CREDIT_NOTE = "urn:oasis:names:specification:ubl:schema:xsd:CreditNote-2";
    private static final String NS_SBD = "http://www.unece.org/cefact/namespaces/StandardBusinessDocumentHeader";

    private static final Map<String, String> NS = Map.of(
            "cac", "urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2",
            "cbc", "urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2",
            "ext", "urn:oasis:names:specification:ubl:schema:xsd:CommonExtensionComponents-2",
            "hrextac", "urn:mfin.gov.hr:schema:xsd:HRExtensionAggregateComponents-1");

    private static final String HR_TAX_SUBTOTAL =
            "ext:UBLExtensions/ext:UBLExtension/ext:ExtensionContent/hrextac:HRFISK20Data/hrextac:HRTaxTotal/hrextac:HRTaxSubtotal";

    private UblParser() {
    }

    /**
     * Strogo čitanje: baca {@link UblException} sa svim pronađenim greškama odjednom.
     *
     * @param xml UBL Invoice ili CreditNote, po želji u StandardBusinessDocument omotnici
     * @return podaci računa, sa svim obveznim poljima
     * @throws UblException ako dokument nije čitljiv ili nedostaju obvezna polja
     */
    public static Racun racun(byte[] xml) {
        var greske = new ArrayList<String>();
        var racun = racun(xml, greske);
        if (!greske.isEmpty()) {
            throw new UblException(greske);
        }
        return racun;
    }

    /**
     * Tolerantno čitanje: greške se dodaju u {@code greske}, a polja koja se nisu mogla pročitati ostaju {@code null}.
     * Korisno za ulazne eRačune koje ne kontrolirate. Ako se takav račun preda klijentu, polja koja nedostaju i iznosi
     * s više od dvije decimale prijave se kao {@link NeispravanZahtjevException}.
     *
     * @param xml    UBL Invoice ili CreditNote, po želji u StandardBusinessDocument omotnici
     * @param greske lista u koju se dodaju pronađene greške
     * @return podaci računa; polja koja se nisu mogla pročitati su {@code null}
     * @throws UblException samo ako dokument uopće nije čitljiv: nije ispravan XML ili ne sadrži Invoice ni CreditNote
     */
    public static Racun racun(byte[] xml, List<String> greske) {
        return racun(parsiraj(xml), greske);
    }

    /**
     * Tolerantno čitanje već parsiranog dokumenta, s istim pravilima kao {@link #racun(byte[], List)}.
     *
     * @param dokument namespace-aware DOM dokument
     * @param greske   lista u koju se dodaju pronađene greške
     * @return podaci računa; polja koja se nisu mogla pročitati su {@code null}
     * @throws UblException ako dokument ne sadrži Invoice ni CreditNote
     */
    public static Racun racun(Document dokument, List<String> greske) {
        var root = izdvoji(dokument);
        var c = new Citac(root, greske);
        boolean invoice = "Invoice".equals(root.getLocalName());
        var prethodni = prethodniRacuni(c, root);
        var izdavatelj = izdavatelj(c, root);
        var primatelj = primatelj(c, root);
        var prijenosi = prijenosiSredstava(c, root);
        var ukupno = ukupanIznos(c, root);
        var raspodjela = raspodjelaPdv(c, root);
        var popusti = new ArrayList<DokumentPopust>();
        var troskovi = new ArrayList<DokumentTrosak>();
        for (var n : c.cvorovi(root, "cac:AllowanceCharge")) {
            Boolean trosak = c.indikator(n, "cbc:ChargeIndicator", "ChargeIndicator");
            if (trosak == null) {
                continue;
            }
            if (trosak) {
                troskovi.add(trosak(c, n));
            } else {
                popusti.add(popust(c, n));
            }
        }
        String vrstaDokumenta = c.obvezanTekst(root, invoice ? "cbc:InvoiceTypeCode" : "cbc:CreditNoteTypeCode", "BT-3 vrsta dokumenta");
        var stavke = stavke(c, root, invoice, vrstaDokumenta);

        return new Racun(
                c.obvezanTekst(root, "cbc:ID", "BT-1 broj računa"),
                c.datum(root, "cbc:IssueDate", "BT-2 datum izdavanja", true),
                vrstaDokumenta,
                c.valuta,
                // CreditNote nema cbc:DueDate; specifikacija navodi samo Invoice, pa se uzima rok plaćanja iz PaymentMeans
                c.datum(root, invoice ? "cbc:DueDate" : "cac:PaymentMeans/cbc:PaymentDueDate", "BT-9 datum dospijeća", false),
                c.obvezanTekst(root, "cbc:ProfileID", "BT-23 vrsta poslovnog procesa"),
                c.tekst(root, "cac:ContractDocumentReference/cbc:ID"),
                c.datum(root, "cac:Delivery/cbc:ActualDeliveryDate", "BT-72 datum isporuke", false),
                prethodni,
                izdavatelj,
                primatelj,
                prijenosi,
                ukupno,
                raspodjela,
                popusti,
                troskovi,
                stavke,
                Boolean.TRUE.equals(c.indikator(root, "cbc:CopyIndicator", null)));
    }

    /**
     * Vraća korijenski UBL element ili jedini izravni poslovni dokument u SBD omotnici.
     * Provjerava strukturu omotnice, ne i sadržaj zaglavlja SBDH.
     *
     * @throws UblException ako dokument nije Invoice/CreditNote ili je omotnica neispravna
     */
    public static Element izdvoji(Document dokument) {
        var root = dokument.getDocumentElement();
        if (jeRacun(root)) {
            return root;
        }
        if (element(root, NS_SBD, "StandardBusinessDocument")) {
            var djeca = new ArrayList<Element>();
            for (var n = root.getFirstChild(); n != null; n = n.getNextSibling()) {
                if (n instanceof Element e) {
                    djeca.add(e);
                } else if ((n.getNodeType() == Node.TEXT_NODE || n.getNodeType() == Node.CDATA_SECTION_NODE)
                        && !n.getTextContent().isBlank()) {
                    throw new UblException(List.of("Neispravna StandardBusinessDocument omotnica"));
                }
            }
            if (djeca.size() == 2 && element(djeca.getFirst(), NS_SBD, "StandardBusinessDocumentHeader")
                    && jeRacun(djeca.getLast())) {
                return djeca.getLast();
            }
            throw new UblException(List.of("StandardBusinessDocument mora sadržavati jedno SBDH zaglavlje i jedan UBL Invoice ili CreditNote"));
        }
        throw new UblException(List.of("Dokument ne sadrži UBL Invoice ni CreditNote"));
    }

    private static boolean jeRacun(Element e) {
        return element(e, NS_INVOICE, "Invoice") || element(e, NS_CREDIT_NOTE, "CreditNote");
    }

    private static boolean element(Element e, String ns, String ime) {
        return e != null && ns.equals(e.getNamespaceURI()) && ime.equals(e.getLocalName());
    }

    private static List<PrethodniRacun> prethodniRacuni(Citac c, Element root) {
        return c.cvorovi(root, "cac:BillingReference").stream()
                .map(n -> new PrethodniRacun(
                        c.obvezanTekst(n, "cac:InvoiceDocumentReference/cbc:ID", "BT-25 broj prethodnog računa"),
                        c.datum(n, "cac:InvoiceDocumentReference/cbc:IssueDate", "BT-26 datum prethodnog računa", true)))
                .toList();
    }

    private static Izdavatelj izdavatelj(Citac c, Element root) {
        var dobavljac = c.cvor(root, "cac:AccountingSupplierParty", "BG-4 prodavatelj");
        if (dobavljac == null) {
            return null;
        }
        return new Izdavatelj(
                c.obvezanTekst(dobavljac, "cac:Party/cac:PartyLegalEntity/cbc:RegistrationName", "BT-27 naziv prodavatelja"),
                c.oib(dobavljac, true),
                c.oibOperatera(dobavljac));
    }

    private static Primatelj primatelj(Citac c, Element root) {
        var kupac = c.cvor(root, "cac:AccountingCustomerParty", "BG-7 kupac");
        if (kupac == null) {
            return null;
        }
        return new Primatelj(
                c.obvezanTekst(kupac, "cac:Party/cac:PartyLegalEntity/cbc:RegistrationName", "BT-44 naziv kupca"),
                c.oib(kupac, false));
    }

    private static List<PrijenosSredstava> prijenosiSredstava(Citac c, Element root) {
        return c.cvorovi(root, "cac:PaymentMeans/cac:PayeeFinancialAccount").stream()
                .map(n -> new PrijenosSredstava(
                        c.obvezanTekst(n, "cbc:ID", "BT-84 identifikator računa za plaćanje"),
                        c.tekst(n, "cbc:Name"),
                        c.tekst(n, "cac:FinancialInstitutionBranch/cbc:ID")))
                .toList();
    }

    private static DokumentUkupanIznos ukupanIznos(Citac c, Element root) {
        var iznosi = c.cvorovi(root, "cac:TaxTotal/cbc:TaxAmount").stream()
                .filter(c::uValutiRacuna).toList();
        BigDecimal pdv = null;
        if (iznosi.size() == 1) {
            pdv = c.broj(iznosi.getFirst(), ".", "BT-110 ukupni PDV", true);
        } else {
            c.greske.add("Očekuje se točno jedan BT-110 ukupni PDV u valuti računa");
        }
        return new DokumentUkupanIznos(
                c.iznos(root, "cac:LegalMonetaryTotal/cbc:LineExtensionAmount", "BT-106 zbroj neto iznosa stavki", true),
                c.iznos(root, "cac:LegalMonetaryTotal/cbc:AllowanceTotalAmount", "BT-107", false),
                c.iznos(root, "cac:LegalMonetaryTotal/cbc:ChargeTotalAmount", "BT-108", false),
                c.iznos(root, "cac:LegalMonetaryTotal/cbc:TaxExclusiveAmount", "BT-109 iznos bez PDV-a", true),
                pdv,
                c.iznos(root, "cac:LegalMonetaryTotal/cbc:TaxInclusiveAmount", "BT-112 iznos s PDV-om", true),
                c.iznos(root, "cac:LegalMonetaryTotal/cbc:PrepaidAmount", "BT-113", false),
                c.iznos(root, "cac:LegalMonetaryTotal/cbc:PayableAmount", "BT-115 iznos za plaćanje", true));
    }

    private static List<RaspodjelaPdv> raspodjelaPdv(Citac c, Element root) {
        var hrRaspodjela = c.cvorovi(root, HR_TAX_SUBTOTAL);
        var raspodjela = !hrRaspodjela.isEmpty()
                ? hrRaspodjela.stream().map(n -> hrRaspodjela(c, root, n)).toList()
                : c.cvorovi(root, "cac:TaxTotal/cac:TaxSubtotal").stream().map(n -> new RaspodjelaPdv(
                        c.obvezanTekst(n, "cac:TaxCategory/cbc:ID", "BT-118 kategorija PDV-a"),
                        c.iznos(n, "cbc:TaxableAmount", "BT-116 oporezivi iznos", true),
                        c.iznos(n, "cbc:TaxAmount", "BT-117 iznos poreza", true),
                        c.broj(n, "cac:TaxCategory/cbc:Percent", "BT-119 stopa", false),
                        c.tekst(n, "cac:TaxCategory/cbc:TaxExemptionReasonCode"),
                        c.tekst(n, "cac:TaxCategory/cbc:TaxExemptionReason"),
                        null)).toList();
        if (raspodjela.isEmpty()) {
            c.greske.add("Nedostaje raščlamba PDV-a (BG-23 ili HR-BG-2)");
        }
        return raspodjela;
    }

    private static RaspodjelaPdv hrRaspodjela(Citac c, Element root, Node n) {
        String kategorija = c.obvezanTekst(n, "hrextac:HRTaxCategory/cbc:ID", "HR-BT-18 kategorija PDV-a");
        var stopa = c.broj(n, "hrextac:HRTaxCategory/cbc:Percent", "HR-BT-19 stopa", false);
        String razlog = c.tekst(n, "hrextac:HRTaxCategory/cbc:TaxExemptionReasonCode");
        String tekstRazloga = c.tekst(n, "hrextac:HRTaxCategory/cbc:TaxExemptionReason");
        if ((razlog == null || tekstRazloga == null) && kategorija != null) {
            var standardna = standardnaKategorija(c, root, kategorija, stopa);
            if (standardna != null) {
                razlog = razlog != null ? razlog : c.tekst(standardna, "cbc:TaxExemptionReasonCode");
                tekstRazloga = tekstRazloga != null ? tekstRazloga : c.tekst(standardna, "cbc:TaxExemptionReason");
            }
        }
        return new RaspodjelaPdv(kategorija, c.iznos(n, "cbc:TaxableAmount", "HR-BT-16 oporezivi iznos", true),
                c.iznos(n, "cbc:TaxAmount", "HR-BT-17 iznos poreza", true), stopa, razlog, tekstRazloga,
                c.tekst(n, "hrextac:HRTaxCategory/cbc:Name"));
    }

    private static Node standardnaKategorija(Citac c, Element root, String kategorija, BigDecimal stopa) {
        for (var kat : c.cvorovi(root, "cac:TaxTotal/cac:TaxSubtotal/cac:TaxCategory")) {
            var s = c.broj(kat, "cbc:Percent", "BT-119 stopa", false);
            if (kategorija.equals(c.tekst(kat, "cbc:ID"))
                    && (stopa == null ? s == null : s != null && stopa.compareTo(s) == 0)) {
                return kat;
            }
        }
        return null;
    }

    private static DokumentTrosak trosak(Citac c, Node n) {
        return new DokumentTrosak(
                c.iznos(n, "cbc:Amount", "BT-99 iznos troška", true),
                c.obvezanTekst(n, "cac:TaxCategory/cbc:ID", "BT-102 kategorija PDV-a troška"),
                c.tekst(n, "cac:TaxCategory/cbc:Name"),
                c.broj(n, "cac:TaxCategory/cbc:Percent", "BT-103", false),
                c.tekst(n, "cac:TaxCategory/cbc:TaxExemptionReason"),
                c.tekst(n, "cac:TaxCategory/cbc:TaxExemptionReasonCode"));
    }

    private static DokumentPopust popust(Citac c, Node n) {
        return new DokumentPopust(
                c.iznos(n, "cbc:Amount", "BT-92 iznos popusta", true),
                c.obvezanTekst(n, "cac:TaxCategory/cbc:ID", "BT-95 kategorija PDV-a popusta"),
                c.broj(n, "cac:TaxCategory/cbc:Percent", "BT-96", false),
                c.tekst(n, "cbc:AllowanceChargeReason"),
                c.tekst(n, "cbc:AllowanceChargeReasonCode"));
    }

    private static List<Stavka> stavke(Citac c, Element root, boolean invoice, String vrstaDokumenta) {
        String kolicina = invoice ? "cbc:InvoicedQuantity" : "cbc:CreditedQuantity";
        var stavke = c.cvorovi(root, invoice ? "cac:InvoiceLine" : "cac:CreditNoteLine").stream()
                .map(n -> new Stavka(
                        c.broj(n, kolicina, "BT-129 količina", true),
                        c.obvezanTekst(n, kolicina + "/@unitCode", "BT-130 jedinica mjere"),
                        c.iznos(n, "cbc:LineExtensionAmount", "BT-131 neto iznos stavke", true),
                        c.iznos(n, "cac:Price/cbc:PriceAmount", "BT-146 neto cijena", true),
                        c.iznos(n, "cac:Price/cac:AllowanceCharge/cbc:BaseAmount", "BT-148", false),
                        c.broj(n, "cac:Price/cbc:BaseQuantity", "BT-149", false),
                        c.tekst(n, "cac:Price/cbc:BaseQuantity/@unitCode"),
                        c.obvezanTekst(n, "cac:Item/cac:ClassifiedTaxCategory/cbc:ID", "BT-151 kategorija PDV-a stavke"),
                        c.broj(n, "cac:Item/cac:ClassifiedTaxCategory/cbc:Percent", "BT-152", false),
                        c.obvezanTekst(n, "cac:Item/cbc:Name", "BT-153 naziv artikla"),
                        c.tekst(n, "cac:Item/cbc:Description"),
                        c.tekst(n, "cac:Item/cac:ClassifiedTaxCategory/cbc:Name"),
                        klasifikacije(c, n, vrstaDokumenta)))
                .toList();
        if (stavke.isEmpty()) {
            c.greske.add("Račun nema nijednu stavku (BG-25)");
        }
        return stavke;
    }

    /** Za odobrenje (381) i predujam (386) klasifikacija artikla se ne unosi (specifikacija 2.0, pogl. 3.1.3.17.13). */
    private static List<KlasifikacijaArtikla> klasifikacije(Citac c, Node stavka, String vrstaDokumenta) {
        if ("381".equals(vrstaDokumenta) || "386".equals(vrstaDokumenta)) {
            return List.of();
        }
        return c.cvorovi(stavka, "cac:Item/cac:CommodityClassification/cbc:ItemClassificationCode[@listID='CG']").stream()
                .map(k -> new KlasifikacijaArtikla(
                        c.tekst(k, "."),
                        c.obvezanTekst(k, "@listID", "BT-158-1 shema klasifikacije"),
                        c.tekst(k, "@listVersionID")))
                .toList();
    }

    private static Document parsiraj(byte[] xml) {
        try {
            return Xml.parsiraj(xml);
        } catch (ParserConfigurationException | SAXException | IOException e) {
            throw new UblException(List.of("Neispravan XML: " + e.getMessage()));
        }
    }

    private static final class Citac {

        private final XPath xp = XPathFactory.newInstance().newXPath();
        private final List<String> greske;

        private final String valuta;

        Citac(Element root, List<String> greske) {
            this.greske = greske;
            xp.setNamespaceContext(new NamespaceContext() {
                public String getNamespaceURI(String prefix) {
                    return NS.getOrDefault(prefix, XMLConstants.NULL_NS_URI);
                }

                public String getPrefix(String uri) {
                    return null;
                }

                public Iterator<String> getPrefixes(String uri) {
                    return null;
                }
            });
            valuta = obvezanTekst(root, "cbc:DocumentCurrencyCode", "BT-5 valuta računa");
        }

        Node cvor(Node ctx, String putanja, String opis) {
            var elementi = cvorovi(ctx, putanja);
            if (elementi.size() > 1) {
                greske.add("Višestruka vrijednost za " + (opis == null ? putanja : opis));
                return null;
            }
            if (elementi.isEmpty()) {
                if (opis != null) {
                    greske.add("Nedostaje " + opis + " (" + putanja + ")");
                }
                return null;
            }
            return elementi.getFirst();
        }

        List<Node> cvorovi(Node ctx, String putanja) {
            try {
                var nl = (NodeList) xp.evaluate(putanja, ctx, XPathConstants.NODESET);
                var lista = new ArrayList<Node>(nl.getLength());
                for (int i = 0; i < nl.getLength(); i++) {
                    lista.add(nl.item(i));
                }
                return lista;
            } catch (XPathExpressionException e) {
                throw new IllegalStateException(putanja, e);
            }
        }

        Boolean indikator(Node ctx, String putanja, String opis) {
            var n = (Element) cvor(ctx, putanja, opis);
            if (n == null) {
                return null;
            }
            if (n.getElementsByTagNameNS("*", "*").getLength() == 0) {
                switch (n.getTextContent().trim()) {
                    case "true", "1" -> { return true; }
                    case "false", "0" -> { return false; }
                }
            }
            greske.add("Neispravan " + putanja);
            return null;
        }

        String tekst(Node ctx, String putanja) {
            return sadrzaj(cvor(ctx, putanja, null));
        }

        private static String sadrzaj(Node n) {
            if (n == null) {
                return null;
            }
            String t = n.getTextContent().trim();
            return t.isEmpty() ? null : t;
        }

        String obvezanTekst(Node ctx, String putanja, String opis) {
            var n = cvor(ctx, putanja, opis);
            String t = sadrzaj(n);
            if (n != null && t == null) {
                greske.add("Nedostaje " + opis + " (" + putanja + ")");
            }
            return t;
        }

        boolean uValutiRacuna(Node n) {
            return valuta != null && valuta.equals(((Element) n).getAttribute("currencyID"));
        }

        BigDecimal iznos(Node ctx, String putanja, String opis, boolean obvezno) {
            var iznosi = cvorovi(ctx, putanja);
            if (iznosi.isEmpty() && !obvezno) {
                return null;
            }
            if (iznosi.size() != 1 || !uValutiRacuna(iznosi.getFirst())) {
                greske.add("Očekuje se točno jedan " + opis + " u valuti računa");
                return null;
            }
            return broj(iznosi.getFirst(), ".", opis, true);
        }

        BigDecimal broj(Node ctx, String putanja, String opis, boolean obvezno) {
            String t = obvezno ? obvezanTekst(ctx, putanja, opis) : tekst(ctx, putanja);
            if (t == null) {
                return null;
            }
            if (!t.matches("[+-]?(?:[0-9]+(?:[.][0-9]*)?|[.][0-9]+)")) {
                greske.add("Neispravan decimalni zapis za " + opis);
                return null;
            }
            try {
                return new BigDecimal(t);
            } catch (NumberFormatException e) {
                greske.add("Neispravan broj za " + opis + ": '" + t + "'");
                return null;
            }
        }

        LocalDate datum(Node ctx, String putanja, String opis, boolean obvezno) {
            String t = obvezno ? obvezanTekst(ctx, putanja, opis) : tekst(ctx, putanja);
            if (t == null) {
                return null;
            }
            try {
                return LocalDate.parse(t);
            } catch (DateTimeParseException e) {
                greske.add("Neispravan datum za " + opis + ": '" + t + "'");
                return null;
            }
        }

        String oib(Node grupa, boolean izdavatelj) {
            String btAdresa = izdavatelj ? "BT-34" : "BT-49";
            String btPorezni = izdavatelj ? "BT-31" : "BT-48";
            var adrese = cvorovi(grupa, "cac:Party/cbc:EndpointID");
            var sheme = cvorovi(grupa, "cac:Party/cac:PartyTaxScheme[cbc:CompanyID[starts-with(normalize-space(.), 'HR')]"
                    + (izdavatelj ? " or cac:TaxScheme/cbc:ID[normalize-space(.)='FRE']" : "") + "]");
            if (sheme.size() > 1 || adrese.size() > 1) {
                greske.add("Višestruka vrijednost za porezni identifikator ili " + btAdresa);
                return null;
            }
            String endpoint = tekst(grupa, "cac:Party/cbc:EndpointID[@schemeID='9934']");
            String oib;
            if (!sheme.isEmpty()) {
                var shema = sheme.getFirst();
                if (izdavatelj && "FRE".equals(tekst(shema, "cac:TaxScheme/cbc:ID"))) {
                    btPorezni = "BT-32";
                }
                String id = obvezanTekst(shema, "cbc:CompanyID", btPorezni);
                if (id == null) {
                    return null;
                }
                oib = id.startsWith("HR") ? id.substring(2) : id;
            } else if (endpoint != null) {
                btPorezni = btAdresa;
                oib = endpoint;
            } else {
                greske.add("OIB nije pronađen ni u " + btPorezni + " ni u " + btAdresa);
                return null;
            }
            if (!Oib.ispravan(oib)) {
                greske.add("Neispravan OIB u " + btPorezni);
                return null;
            }
            if (endpoint != null && !endpoint.equals(oib)) {
                greske.add("Različiti OIB-i u " + btPorezni + " i " + btAdresa);
                return null;
            }
            return oib;
        }

        String oibOperatera(Node dobavljac) {
            String oib = obvezanTekst(dobavljac, "cac:SellerContact/cbc:ID", "HR-BT-5 OIB operatera");
            if (oib != null && !Oib.ispravan(oib)) {
                greske.add("Neispravan OIB u HR-BT-5 OIB operatera");
                return null;
            }
            return oib;
        }
    }
}

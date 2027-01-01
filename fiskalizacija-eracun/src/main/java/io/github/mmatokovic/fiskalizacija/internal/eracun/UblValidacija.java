package io.github.mmatokovic.fiskalizacija.internal.eracun;

import com.helger.base.location.ILocation;
import com.helger.hrubl.EHrUblDocumentType;
import com.helger.phive.api.EValidationBaseType;
import com.helger.phive.api.artefact.IValidationArtefact;
import com.helger.phive.api.execute.ValidationContext;
import com.helger.phive.api.execute.ValidationExecutionManager;
import com.helger.phive.api.executorset.IValidationExecutorSet;
import com.helger.phive.api.executorset.ValidationExecutorSet;
import com.helger.phive.api.executorset.ValidationExecutorSetRegistry;
import com.helger.phive.api.result.ValidationResultList;
import com.helger.phive.en16931.EN16931Validation;
import com.helger.phive.eracun.HReRacunValidation;
import com.helger.phive.xml.source.IValidationSourceXML;
import com.helger.phive.xml.source.ValidationSourceXML;
import com.helger.phive.xml.xsd.ValidationExecutorXSD;
import io.github.mmatokovic.fiskalizacija.b2b.UblException;
import io.github.mmatokovic.fiskalizacija.b2b.UblParser;
import io.github.mmatokovic.fiskalizacija.eracun.ERacunValidator;
import io.github.mmatokovic.fiskalizacija.eracun.Nalaz;
import io.github.mmatokovic.fiskalizacija.eracun.RezultatValidacije;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.xml.sax.SAXException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;

public final class UblValidacija {

    private UblValidacija() {
    }

    public static RezultatValidacije validiraj(byte[] xml) {
        Document dokument;
        try {
            dokument = parsiraj(xml);
        } catch (ParserConfigurationException | SAXException | IOException e) {
            return greska("Neispravan XML: " + e.getMessage(), Nalaz.Sloj.XML);
        }
        Element ubl;
        try {
            ubl = UblParser.izdvoji(dokument);
        } catch (UblException e) {
            return greska(e.getMessage(), Nalaz.Sloj.OMOTNICA);
        }
        boolean racun = "Invoice".equals(ubl.getLocalName());
        boolean novaPravila = od2027(ubl);
        var pravila = novaPravila
                ? (racun ? Registar.RACUN_BEZ_HR : Registar.ODOBRENJE_BEZ_HR)
                : (racun ? Registar.RACUN : Registar.ODOBRENJE);
        var izvor = ubl == dokument.getDocumentElement()
                ? ValidationSourceXML.create(null, dokument)
                : ValidationSourceXML.createPartial(null, ubl);
        var rezultati = ValidationExecutionManager.executeValidation(
                pravila, izvor, ValidationContext.createDefault(Locale.ROOT));

        return rezultat(rezultati, novaPravila ? null : ERacunValidator.VERZIJA_HR_PRAVILA);
    }

    private static boolean od2027(Element ubl) {
        for (var n = ubl.getFirstChild(); n != null; n = n.getNextSibling()) {
            if ("IssueDate".equals(n.getLocalName())
                    && "urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2".equals(n.getNamespaceURI())) {
                try {
                    return LocalDate.parse(n.getTextContent().strip(), DateTimeFormatter.ISO_DATE)
                            .getYear() >= 2027;
                } catch (DateTimeParseException e) {
                    return false;
                }
            }
        }
        return false;
    }

    static RezultatValidacije rezultat(ValidationResultList rezultati, String verzijaHrPravila) {
        var nalazi = new ArrayList<Nalaz>();
        var ispravniSlojevi = EnumSet.noneOf(Nalaz.Sloj.class);
        for (var rezultat : rezultati) {
            if (rezultat.getValidity().isSkipped()) {
                continue;
            }
            var sloj = sloj(rezultat.getValidationArtefact());
            if (rezultat.getValidity().isValid()) {
                ispravniSlojevi.add(sloj);
            }
            for (var e : rezultat.getErrorList()) {
                if (e.isError() || e.isFailure()) {
                    nalazi.add(new Nalaz(e.isError() ? Nalaz.Razina.GRESKA : Nalaz.Razina.UPOZORENJE,
                            e.getErrorID(), e.getErrorText(Locale.ROOT),
                            lokacija(e.getErrorFieldName(), e.getErrorLocation()), sloj));
                }
            }
        }
        if (verzijaHrPravila == null) {
            nalazi.add(new Nalaz(Nalaz.Razina.UPOZORENJE, null,
                    "HR CIUS pravila za dokumente izdane od 1. 1. 2027. nisu dostupna.",
                    "cbc:IssueDate", Nalaz.Sloj.HR_CIUS));
        }
        var valjanost = rezultati.getOverallValidity();
        boolean neispravan = valjanost.isInvalid() || nalazi.stream().anyMatch(n -> n.razina() == Nalaz.Razina.GRESKA);
        boolean ispravan = verzijaHrPravila != null && valjanost.isValid()
                && ispravniSlojevi.containsAll(EnumSet.of(Nalaz.Sloj.XSD, Nalaz.Sloj.EN_16931, Nalaz.Sloj.HR_CIUS));
        var ishod = neispravan ? RezultatValidacije.Ishod.NEISPRAVAN
                : ispravan ? RezultatValidacije.Ishod.ISPRAVAN : RezultatValidacije.Ishod.NEPOTPUN;
        return new RezultatValidacije(nalazi, verzijaHrPravila, ishod);
    }

    private static Nalaz.Sloj sloj(IValidationArtefact artefakt) {
        if (artefakt.getValidationType().getBaseType() == EValidationBaseType.XSD) {
            return Nalaz.Sloj.XSD;
        }
        String putanja = artefakt.getRuleResourcePath();
        if (putanja.endsWith("HR-CIUS-EXT-EN16931-UBL.xslt")) {
            return Nalaz.Sloj.HR_CIUS;
        }
        if (putanja.endsWith("EN16931-UBL-validation.xslt")) {
            return Nalaz.Sloj.EN_16931;
        }
        return Nalaz.Sloj.NEPOZNAT;
    }

    private static String lokacija(String polje, ILocation mjesto) {
        if (polje != null && !polje.isBlank()) {
            return polje;
        }
        return mjesto != null && mjesto.hasLineNumber() ? "redak " + mjesto.getLineNumber() : null;
    }

    private static RezultatValidacije greska(String poruka, Nalaz.Sloj sloj) {
        return new RezultatValidacije(List.of(new Nalaz(Nalaz.Razina.GRESKA, null, poruka, null, sloj)),
                null, RezultatValidacije.Ishod.NEISPRAVAN);
    }

    private static Document parsiraj(byte[] xml) throws ParserConfigurationException, SAXException, IOException {
        var dbf = DocumentBuilderFactory.newDefaultInstance();
        dbf.setNamespaceAware(true);
        dbf.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        dbf.setXIncludeAware(false);
        dbf.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        dbf.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        dbf.setAttribute("jdk.xml.maxElementDepth", "256");
        return dbf.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
    }

    private static final class Registar {

        static final IValidationExecutorSet<IValidationSourceXML> RACUN;
        static final IValidationExecutorSet<IValidationSourceXML> ODOBRENJE;

        static final IValidationExecutorSet<IValidationSourceXML> RACUN_BEZ_HR;
        static final IValidationExecutorSet<IValidationSourceXML> ODOBRENJE_BEZ_HR;

        static {
            var registar = new ValidationExecutorSetRegistry<IValidationSourceXML>();
            EN16931Validation.initEN16931(registar);
            HReRacunValidation.init(registar);
            RACUN = sHrvatskomShemom(registar.getOfID(HReRacunValidation.VID_HR_ERACUN_UBL_INVOICE_104),
                    EHrUblDocumentType.INVOICE);
            ODOBRENJE = sHrvatskomShemom(registar.getOfID(HReRacunValidation.VID_HR_ERACUN_UBL_CREDITNOTE_104),
                    EHrUblDocumentType.CREDIT_NOTE);
            RACUN_BEZ_HR = bezHr(RACUN);
            ODOBRENJE_BEZ_HR = bezHr(ODOBRENJE);
        }

        private static IValidationExecutorSet<IValidationSourceXML> bezHr(IValidationExecutorSet<IValidationSourceXML> pravila) {
            var izvrsitelji = pravila.getAllExecutors();
            if (!izvrsitelji.removeIf(i -> sloj(i.getValidationArtefact()) == Nalaz.Sloj.HR_CIUS)) {
                throw new IllegalStateException("Nedostaje HR CIUS sloj");
            }
            return ValidationExecutorSet.create(pravila.getID(), pravila.getDisplayName(), pravila.getStatus(), izvrsitelji);
        }

        /** Zadržava EN/HR Schematrone iz PHIVE-a, ali uključuje HR ekstenziju u UBL XSD sloj. */
        private static IValidationExecutorSet<IValidationSourceXML> sHrvatskomShemom(
                IValidationExecutorSet<IValidationSourceXML> pravila, EHrUblDocumentType tip) {
            var izvrsitelji = pravila.getAllExecutors();
            if (izvrsitelji.isEmpty() || sloj(izvrsitelji.getFirst().getValidationArtefact()) != Nalaz.Sloj.XSD
                    || izvrsitelji.stream().filter(i -> sloj(i.getValidationArtefact()) == Nalaz.Sloj.XSD).count() != 1) {
                throw new IllegalStateException("Neočekivani XSD slojevi u " + pravila.getID());
            }
            izvrsitelji.set(0, ValidationExecutorXSD.create(tip.getAllXsdResources()));
            return ValidationExecutorSet.create(pravila.getID(), pravila.getDisplayName(), pravila.getStatus(), izvrsitelji);
        }
    }
}

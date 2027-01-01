package io.github.mmatokovic.fiskalizacija.eracun;

import com.helger.ubl21.UBL21Marshaller;
import io.github.mmatokovic.fiskalizacija.b2b.Odbijanje;
import oasis.names.specification.ubl.schema.xsd.applicationresponse_21.ApplicationResponseType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.DocumentReferenceType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.DocumentResponseType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.PartyIdentificationType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.PartyType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.ResponseType;
import oasis.names.specification.ubl.schema.xsd.commonaggregatecomponents_21.StatusType;
import oasis.names.specification.ubl.schema.xsd.commonbasiccomponents_21.DescriptionType;

import java.time.LocalTime;
import java.util.Objects;

/** Izrada UBL ApplicationResponse za izdavatelja računa. Odbijanje se zasebno prijavljuje Poreznoj. */
public final class UblOdgovor {

    private static final String PROFIL = "urn:mfin.gov.hr:AplikacijskiOdgovor-2025:1.0";

    private UblOdgovor() {
    }

    public static byte[] odbij(String brojOdgovora, LocalTime vrijeme, Odbijanje odbijanje) {
        return odbij(brojOdgovora, vrijeme, odbijanje, null);
    }

    /** Šifra poslovne jedinice izdavatelja za HR99 može biti {@code null}. */
    public static byte[] odbij(String brojOdgovora, LocalTime vrijeme, Odbijanje o, String jedinicaIzdavatelja) {
        ERacun.obvezan(brojOdgovora, "Broj odgovora");
        ERacun.obvezan(o.brojDokumenta(), "Broj računa");
        ERacun.obvezan(o.razlogOdbijanja(), "Razlog odbijanja");
        Objects.requireNonNull(o.datumIzdavanja(), "datumIzdavanja");
        Objects.requireNonNull(o.datumOdbijanja(), "datumOdbijanja");
        var dokument = new ApplicationResponseType();
        dokument.setCustomizationID(PROFIL);
        dokument.setProfileID(PROFIL);
        dokument.setID(brojOdgovora);
        dokument.setIssueDate(o.datumOdbijanja());
        dokument.setIssueTime(vrijeme.withNano(0));
        dokument.setSenderParty(stranka(o.oibPorezniBrojPrimatelja()));
        var primatelj = stranka(o.oibPorezniBrojIzdavatelja());
        if (jedinicaIzdavatelja != null) {
            ERacun.obvezan(jedinicaIzdavatelja, "Šifra poslovne jedinice");
            var id = new PartyIdentificationType();
            id.setID("9934:" + o.oibPorezniBrojIzdavatelja() + "::HR99:" + jedinicaIzdavatelja);
            primatelj.addPartyIdentification(id);
        }
        dokument.setReceiverParty(primatelj);

        var odgovor = new ResponseType();
        odgovor.setResponseCode("RE").setListID("UNCL4343OpSubset");
        odgovor.addDescription(new DescriptionType(o.razlogOdbijanja()));
        var status = new StatusType();
        status.setStatusReasonCode(o.vrstaRazlogaOdbijanja().name()).setListID("MFINVrstaRazlogaOdbijanja");
        odgovor.addStatus(status);
        var racun = new DocumentReferenceType();
        racun.setID(o.brojDokumenta());
        racun.setIssueDate(o.datumIzdavanja());
        var veza = new DocumentResponseType();
        veza.setResponse(odgovor);
        veza.addDocumentReference(racun);
        dokument.addDocumentResponse(veza);
        return Objects.requireNonNull(UBL21Marshaller.applicationResponse().getAsBytes(dokument),
                "Serijalizacija aplikacijskog odgovora nije uspjela");
    }

    private static PartyType stranka(String oib) {
        ERacun.provjeriOib(oib);
        var stranka = new PartyType();
        stranka.setEndpointID(oib).setSchemeID("9934");
        return stranka;
    }
}

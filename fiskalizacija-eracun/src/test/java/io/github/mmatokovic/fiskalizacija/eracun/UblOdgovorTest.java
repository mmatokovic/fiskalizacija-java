package io.github.mmatokovic.fiskalizacija.eracun;

import com.helger.ubl21.UBL21Marshaller;
import io.github.mmatokovic.fiskalizacija.b2b.Odbijanje;
import io.github.mmatokovic.fiskalizacija.b2b.VrstaRazlogaOdbijanja;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.LocalDate;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class UblOdgovorTest {

    @ParameterizedTest
    @EnumSource(VrstaRazlogaOdbijanja.class)
    void odbijanje(VrstaRazlogaOdbijanja vrsta) {
        var o = new Odbijanje("123-1-1", LocalDate.of(2026, 7, 10), "12345678903", "11111111119",
                LocalDate.of(2026, 7, 13), vrsta, "Razlika < 10 & pogrešna količina");
        var vrijeme = LocalTime.of(15, 14, 35);
        var xml = UblOdgovor.odbij("789", vrijeme, o, "0000");
        var dokument = UBL21Marshaller.applicationResponse().read(xml);
        assertThat(dokument.getSenderParty().getEndpointIDValue()).isEqualTo("11111111119");
        assertThat(dokument.getReceiverParty().getEndpointIDValue()).isEqualTo("12345678903");
        assertThat(dokument.getReceiverParty().getPartyIdentification().getFirst().getIDValue())
                .isEqualTo("9934:12345678903::HR99:0000");
        var veza = dokument.getDocumentResponse().getFirst();
        assertThat(veza.getDocumentReference().getFirst().getIDValue()).isEqualTo("123-1-1");
        assertThat(veza.getResponse().getResponseCodeValue()).isEqualTo("RE");
        assertThat(veza.getResponse().getResponseCode().getListID()).isEqualTo("UNCL4343OpSubset");
        assertThat(veza.getResponse().getStatus().getFirst().getStatusReasonCode().getListID())
                .isEqualTo("MFINVrstaRazlogaOdbijanja");
        assertThat(veza.getResponse().getDescription().getFirst().getValue()).isEqualTo(o.razlogOdbijanja());
        assertThat(veza.getResponse().getStatus().getFirst().getStatusReasonCodeValue()).isEqualTo(vrsta.name());
        assertThatIllegalArgumentException().isThrownBy(() -> UblOdgovor.odbij(" ", vrijeme, o));
        var bezJedinice = UBL21Marshaller.applicationResponse().read(UblOdgovor.odbij("789", vrijeme, o));
        assertThat(bezJedinice.getReceiverParty().getPartyIdentification()).isEmpty();
        var pogresan = new Odbijanje(o.brojDokumenta(), o.datumIzdavanja(), "12345678901",
                o.oibPorezniBrojPrimatelja(), o.datumOdbijanja(), vrsta, o.razlogOdbijanja());
        assertThatIllegalArgumentException().isThrownBy(() -> UblOdgovor.odbij("789", vrijeme, pogresan));
    }
}

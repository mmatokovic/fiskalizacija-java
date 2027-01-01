package io.github.mmatokovic.fiskalizacija.internal.eracun;

import com.helger.diagnostics.error.list.ErrorList;
import com.helger.io.resource.ClassPathResource;
import com.helger.phive.api.EValidationType;
import com.helger.phive.api.artefact.ValidationArtefact;
import com.helger.phive.api.result.ValidationResult;
import com.helger.phive.api.result.ValidationResultList;
import com.helger.phive.api.validity.EExtendedValidity;
import io.github.mmatokovic.fiskalizacija.eracun.RezultatValidacije;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UblValidacijaTest {

    @Test
    void praznaValidacijaNijeUspjesna() {
        var r = UblValidacija.rezultat(ValidationResultList.createNoSource(), "1.0.4");

        assertEquals(RezultatValidacije.Ishod.NEPOTPUN, r.ishod());
        assertFalse(r.ispravan());
        assertTrue(r.greske().isEmpty());
    }

    @Test
    void neprimijenjenObvezanSlojNijeUspjesnaValidacija() {
        var rezultati = ValidationResultList.createNoSource();
        rezultati.add(new ValidationResult(new ValidationArtefact(EValidationType.XSD, new ClassPathResource("invoice.xsd")),
                new ErrorList(), EExtendedValidity.VALID, Duration.ZERO));
        rezultati.add(new ValidationResult(new ValidationArtefact(EValidationType.SCHEMATRON_XSLT2,
                new ClassPathResource("EN16931-UBL-validation.xslt")), new ErrorList(), EExtendedValidity.VALID, Duration.ZERO));
        rezultati.add(ValidationResult.createNotApplicableResult(new ValidationArtefact(EValidationType.SCHEMATRON_XSLT2,
                new ClassPathResource("HR-CIUS-EXT-EN16931-UBL.xslt")), Duration.ZERO));

        assertTrue(rezultati.getOverallValidity().isValid());
        var r = UblValidacija.rezultat(rezultati, "1.0.4");
        assertEquals(RezultatValidacije.Ishod.NEPOTPUN, r.ishod());
        assertFalse(r.ispravan());
    }
}

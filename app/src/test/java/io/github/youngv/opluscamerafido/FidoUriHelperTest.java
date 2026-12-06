package io.github.youngv.opluscamerafido;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class FidoUriHelperTest {

    @Test
    public void normalizeFidoUri_acceptsUpperAndLowerCase() {
        String upper = "FIDO:/012345678901234567890123456789";
        String lower = "fido:/987654321098765432109876543210";

        assertEquals(upper, FidoUriHelper.normalizeFidoUri(upper));
        assertEquals(lower, FidoUriHelper.normalizeFidoUri(lower));
        assertEquals(upper, FidoUriHelper.normalizeFidoUri("  " + upper + "\n"));
    }

    @Test
    public void normalizeFidoUri_normalizesMixedCaseScheme() {
        assertEquals(
                "FIDO:/1234567890",
                FidoUriHelper.normalizeFidoUri("Fido:/1234567890")
        );
    }

    @Test
    public void normalizeFidoUri_rejectsNonFidoAndMalformed() {
        assertNull(FidoUriHelper.normalizeFidoUri(null));
        assertNull(FidoUriHelper.normalizeFidoUri(""));
        assertNull(FidoUriHelper.normalizeFidoUri("   "));
        assertNull(FidoUriHelper.normalizeFidoUri("FIDO:/"));
        assertNull(FidoUriHelper.normalizeFidoUri("fido:/   "));
        assertNull(FidoUriHelper.normalizeFidoUri("FIDO:/1234 5678"));
        assertNull(FidoUriHelper.normalizeFidoUri("https://webauthn.me/"));
        assertNull(FidoUriHelper.normalizeFidoUri("WIFI:S:Home;T:WPA;P:secret;;"));
    }

    @Test
    public void shouldRetargetTarget_redirectsOppoAndImplicitTargetsOnly() {
        assertTrue(FidoUriHelper.shouldRetargetTarget(null, null));
        assertTrue(FidoUriHelper.shouldRetargetTarget("", null));
        assertTrue(FidoUriHelper.shouldRetargetTarget("com.fido.fido2client", null));
        assertTrue(FidoUriHelper.shouldRetargetTarget("com.oplus.credential", null));
        assertTrue(FidoUriHelper.shouldRetargetTarget(null, "com.fido.fido2client"));
        assertTrue(FidoUriHelper.shouldRetargetTarget(null, "com.oplus.credential"));

        assertFalse(FidoUriHelper.shouldRetargetTarget(FidoUriHelper.GMS_PACKAGE, null));
        assertFalse(FidoUriHelper.shouldRetargetTarget(null, FidoUriHelper.GMS_PACKAGE));
        assertFalse(FidoUriHelper.shouldRetargetTarget("com.example.customfido", null));
        assertFalse(FidoUriHelper.shouldRetargetTarget("com.fido.fido2client", FidoUriHelper.GMS_PACKAGE));
    }

    @Test
    public void extractFidoUriFromEntity_supportsGetterBasedEntity() {
        Object entity = new Object() {
            @SuppressWarnings("unused")
            public String getDisplayResult() {
                return "FIDO:/111222333444555";
            }
        };
        assertEquals("FIDO:/111222333444555", FidoUriHelper.extractFidoUriFromEntity(entity));
    }

    @Test
    public void extractFidoUriFromEntity_supportsObfuscatedFieldBasedEntity() {
        class BaseParseData {
            @SuppressWarnings("unused")
            private final String b = "FIDO:/999888777666";
        }
        class SubParseData extends BaseParseData {
            @SuppressWarnings("unused")
            private final String e = "not-fido";
        }
        assertEquals("FIDO:/999888777666", FidoUriHelper.extractFidoUriFromEntity(new SubParseData()));
    }

    @Test
    public void extractFidoUriFromEntity_ignoresStaticFieldsAndNonFidoEntities() {
        class NonFidoEntity {
            @SuppressWarnings("unused")
            private static final String CONSTANT = "FIDO:/should_not_match";
            @SuppressWarnings("unused")
            private final String b = "https://example.com";
        }
        assertNull(FidoUriHelper.extractFidoUriFromEntity(new NonFidoEntity()));
        assertNull(FidoUriHelper.extractFidoUriFromEntity(null));
    }

    @Test
    public void isSupportedScope_matchesCameraAndOcrScannerOnly() {
        assertTrue(FidoUriHelper.isSupportedScope("com.oplus.camera"));
        assertTrue(FidoUriHelper.isSupportedScope("com.coloros.ocrscanner"));
        assertFalse(FidoUriHelper.isSupportedScope("com.google.android.gms"));
        assertFalse(FidoUriHelper.isSupportedScope(null));
    }
}

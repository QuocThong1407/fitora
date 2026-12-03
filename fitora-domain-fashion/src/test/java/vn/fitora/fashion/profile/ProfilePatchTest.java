// fitora-domain-fashion/src/test/java/vn/fitora/fashion/profile/ProfilePatchTest.java
package vn.fitora.fashion.profile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import vn.fitora.fashion.catalog.Gender;

class ProfilePatchTest {

    @Test
    void genderOnlyIsValid() {
        ProfilePatch p = new ProfilePatch(true, Gender.FEMALE, false, "ignored");
        assertEquals(Gender.FEMALE, p.gender());
        assertNull(p.stylePreference());
    }

    @Test
    void styleIsStripped() {
        ProfilePatch p = new ProfilePatch(false, Gender.MALE, true, "  casual  ");
        assertEquals("casual", p.stylePreference());
        assertNull(p.gender());
    }

    @Test
    void nullClearsFields() {
        ProfilePatch p = new ProfilePatch(true, null, true, null);
        assertNull(p.gender());
        assertNull(p.stylePreference());
    }

    @Test
    void emptyPatchRejected() {
        assertThrows(IllegalArgumentException.class, () -> new ProfilePatch(false, null, false, null));
    }

    @Test
    void unisexRejected() {
        assertThrows(IllegalArgumentException.class, () -> new ProfilePatch(true, Gender.UNISEX, false, null));
    }

    @Test
    void blankOrTooLongStyleRejected() {
        assertThrows(IllegalArgumentException.class, () -> new ProfilePatch(false, null, true, "   "));
        assertThrows(IllegalArgumentException.class, () -> new ProfilePatch(false, null, true, "a".repeat(201)));
    }
}
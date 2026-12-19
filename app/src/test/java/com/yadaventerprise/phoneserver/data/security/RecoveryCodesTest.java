package com.yadaventerprise.phoneserver.data.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.security.SecureRandom;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;

public class RecoveryCodesTest {

    @Test
    public void generatesDistinctWellFormedCodes() {
        List<String> codes = RecoveryCodes.generate(10, new SecureRandom(new byte[] {7}));
        assertEquals(10, codes.size());
        Set<String> unique = new HashSet<>(codes);
        assertEquals(10, unique.size());
        for (String code : codes) {
            assertEquals(11, code.length());
            assertEquals('-', code.charAt(5));
            assertTrue(RecoveryCodes.isValidFormat(code));
        }
    }

    @Test
    public void normalizesCommonTranscriptionMistakes() {
        assertEquals("0111234567", RecoveryCodes.normalize("0I1L234567"));
        assertEquals("01123456789", RecoveryCodes.normalize("o-i l 2-3 4 5-6 7 8 9"));
        assertEquals("ABCDEFGHJKMNPQ", RecoveryCodes.normalize("abcdefghj-kmnpq"));
    }

    @Test
    public void hashIsStableDomainSeparatedAndNeverContainsCode() {
        String code = "AB3DE-FG7JK";
        String hash = RecoveryCodes.hash(code);
        assertEquals(64, hash.length());
        assertEquals(hash, RecoveryCodes.hash("ab3de-fg7jk"));
        assertFalse(hash.toLowerCase().contains(RecoveryCodes.normalize(code).toLowerCase()));
        assertNotEquals(hash, RecoveryCodes.hash("AB3DE-FG7JM"));
    }

    @Test
    public void rejectsMalformedCodes() {
        assertFalse(RecoveryCodes.isValidFormat("UUUUU-UUUUU"));
        assertFalse(RecoveryCodes.isValidFormat("SHORT"));
        assertFalse(RecoveryCodes.isValidFormat(null));
    }

    @Test(expected = IllegalArgumentException.class)
    public void refusesToHashMalformedCode() {
        RecoveryCodes.hash("not-a-code");
    }
}

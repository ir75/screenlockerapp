package com.screenlocker.poc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

/** android.util.Base64 is an Android framework class — needs Robolectric's shadow. */
@RunWith(RobolectricTestRunner.class)
public class PasswordUtilTest {

    @Test
    public void verify_acceptsTheCorrectPassword() {
        String salt = PasswordUtil.randomSalt();
        String hash = PasswordUtil.hash("correct-horse", salt);
        assertTrue(PasswordUtil.verify("correct-horse", salt, hash));
    }

    @Test
    public void verify_rejectsAWrongPassword() {
        String salt = PasswordUtil.randomSalt();
        String hash = PasswordUtil.hash("correct-horse", salt);
        assertFalse(PasswordUtil.verify("wrong-password", salt, hash));
    }

    @Test
    public void hash_isDeterministicForTheSamePasswordAndSalt() {
        String salt = PasswordUtil.randomSalt();
        assertEquals(PasswordUtil.hash("same-password", salt), PasswordUtil.hash("same-password", salt));
    }

    @Test
    public void hash_differsAcrossDifferentSalts() {
        String saltA = PasswordUtil.randomSalt();
        String saltB = PasswordUtil.randomSalt();
        assertNotEquals(PasswordUtil.hash("same-password", saltA), PasswordUtil.hash("same-password", saltB));
    }

    @Test
    public void randomSalt_isNotFixed() {
        assertNotEquals(PasswordUtil.randomSalt(), PasswordUtil.randomSalt());
    }

    @Test
    public void randomPassword_avoidsAmbiguousCharacters() {
        for (int i = 0; i < 50; i++) {
            String password = PasswordUtil.randomPassword();
            assertEquals(10, password.length());
            for (char c : password.toCharArray()) {
                assertTrue("unexpected ambiguous character: " + c,
                        "0O1lI".indexOf(c) == -1);
            }
        }
    }
}

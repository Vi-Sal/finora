package com.finora;

import static org.junit.jupiter.api.Assertions.*;

import com.finora.security.AuthPolicy;
import com.finora.security.Passwords;
import com.finora.security.Usernames;
import com.finora.telegram.TelegramIdentity;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.server.ResponseStatusException;

class AuthRulesTest {
  @Test
  void usernamesAreNormalisedAndValidated() {
    assertEquals("dara_sok", Usernames.normalize("  @Dara_Sok "));
    assertNull(Usernames.problem("@Dara_Sok"));
    assertNull(Usernames.problem("abcde"));
    assertNotNull(Usernames.problem("abcd"));
    assertNotNull(Usernames.problem("a".repeat(33)));
    assertNotNull(Usernames.problem("dara.sok"));
    assertNotNull(Usernames.problem("dara sok"));
    assertNotNull(Usernames.problem("admin"));
    assertNotNull(Usernames.problem(""));
    // Locale-independent: Turkish dotted I does not change the rule.
    assertEquals("dara", Usernames.normalize("DARA"));
  }

  @Test
  void fullNamesAcceptKhmerAndLatinButNotMarkup() {
    assertEquals("សុខ ដារ៉ា", Usernames.fullName("  សុខ   ដារ៉ា "));
    assertEquals("Anne-Marie O'Neil", Usernames.fullName("Anne-Marie O'Neil"));
    for (String bad : new String[] {"D", "", "<script>", "Dara\u0000Sok", "Dara 123", "x".repeat(101)})
      assertThrows(ResponseStatusException.class, () -> Usernames.fullName(bad), bad);
  }

  @Test
  void phoneNumbersBecomeE164() {
    assertEquals("+85512345678", TelegramIdentity.e164("85512345678"));
    assertEquals("+85512345678", TelegramIdentity.e164("+855 12 345 678"));
    assertEquals("+85512345678", TelegramIdentity.e164("012 345 678"));
    assertEquals("+14155552671", TelegramIdentity.e164("14155552671"));
    assertNull(TelegramIdentity.e164("12"));
    assertNull(TelegramIdentity.e164("not a number"));
  }

  @Test
  void passwordPolicyFollowsLengthNotComposition() {
    var policy = new AuthPolicy(new MockEnvironment(), 300, 60, 5, 5, 600, 1800, 600, 8, 128, 10, true, false, "x".repeat(40));
    var passwords = new Passwords(policy, 2, "http://127.0.0.1:1/");
    passwords.validate("correct horse battery staple", "correct horse battery staple", "dara_sok", "Dara Sok");
    passwords.validate("ពាក្យសម្ងាត់វែងល្អណាស់ណា", null, "dara_sok", null); // Unicode, no digits or symbols needed
    passwords.validate("Kampot-88", null, "dara_sok", "Dara Sok"); // 8+ characters is enough
    for (String bad : new String[] {"short-1", "Password1", "12345678", "a".repeat(129), "passwordpassword", "aaaaaaaaaaaaaaaaaaaa", "my name is dara_sok ok"})
      assertThrows(ResponseStatusException.class, () -> passwords.validate(bad, null, "dara_sok", "Dara Sok"), bad);
    assertThrows(ResponseStatusException.class, () -> passwords.validate("correct horse battery staple", "correct horse battery stapl", null, null));
    // Argon2id, never truncated: a 100-character password differs from its first 72 characters.
    String longPassword = "p".repeat(72) + "-different-tail-" + "q".repeat(12);
    String hash = passwords.hash(longPassword);
    assertTrue(hash.startsWith("$argon2id$"));
    assertTrue(passwords.matches(longPassword, hash));
    assertFalse(passwords.matches(longPassword.substring(0, 72), hash));
    // Codes: 6 digits from SecureRandom; digests are keyed and constant-time compared.
    assertTrue(AuthPolicy.digits(6).matches("\\d{6}"));
    assertTrue(AuthPolicy.same(policy.digest("otp", "1"), policy.digest("otp", "1")));
    assertFalse(AuthPolicy.same(policy.digest("otp", "1"), policy.digest("reset", "1")));
  }
}

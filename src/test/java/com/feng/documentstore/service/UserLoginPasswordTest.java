package com.feng.documentstore.service;

import com.feng.documentstore.interceptor.JwtInterceptor;
import com.feng.documentstore.model.domain.User;
import com.feng.documentstore.service.impl.UserServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserLoginPasswordTest {

    private UserServiceImpl userService;
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void setUp() {
        userService = new UserServiceImpl();
        passwordEncoder = new BCryptPasswordEncoder();
        ReflectionTestUtils.setField(userService, "passwordEncoder", passwordEncoder);
    }

    @Test
    void matchesBcryptHash() {
        User user = new User();
        user.setPassword(passwordEncoder.encode("secret"));
        assertTrue(userService.matchesPassword(user, "secret"));
        assertFalse(userService.matchesPassword(user, "wrong"));
    }

    @Test
    void upgradesPlaintextToBcryptOnMatch() {
        User user = new User();
        user.setPassword("plain-password");
        assertTrue(userService.matchesPassword(user, "plain-password"));
        assertTrue(user.getPassword().startsWith("$2"));
        assertTrue(passwordEncoder.matches("plain-password", user.getPassword()));
        assertFalse(userService.matchesPassword(user, "plain-passwordx"));
    }

    @Test
    void plaintextMismatchDoesNotUpgrade() {
        User user = new User();
        user.setPassword("stored-plain");
        assertFalse(userService.matchesPassword(user, "other"));
        assertEquals("stored-plain", user.getPassword());
    }

    @Test
    void bcryptHashSubmittedAsPasswordDoesNotMatchOrRehash() {
        String hash = passwordEncoder.encode("secret");
        User user = new User();
        user.setPassword(hash);
        assertFalse(userService.matchesPassword(user, hash));
        assertEquals(hash, user.getPassword());
    }

    @Test
    void nullTokenVersionCoercedToZero() {
        assertEquals(0, JwtInterceptor.effectiveTokenVersion(null));
        assertEquals(3, JwtInterceptor.effectiveTokenVersion(3));
    }

    @Test
    void loginNormalizeSetsNullTokenVersionToZero() {
        User user = new User();
        user.setTokenVersion(null);
        UserServiceImpl.ensureTokenVersion(user);
        assertEquals(0, user.getTokenVersion());
        assertEquals(0, JwtInterceptor.effectiveTokenVersion(user.getTokenVersion()));

        user.setTokenVersion(5);
        UserServiceImpl.ensureTokenVersion(user);
        assertEquals(5, user.getTokenVersion());
    }
}

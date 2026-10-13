package com.feng.documentstore.utils;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtUtilTest {

    private JwtUtil jwtUtil;

    @BeforeEach
    void setUp() {
        jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "secretKey", "test-secret-key-for-jwt-util-unit-tests-32b");
        ReflectionTestUtils.setField(jwtUtil, "expirationTime", 3600000L);
    }

    @Test
    void generateAndParse_userIdAndVersion() {
        String token = jwtUtil.generateToken(42L, 3);
        assertEquals(42L, jwtUtil.getUserId(token));
        assertEquals(3, jwtUtil.getTokenVersion(token));
        assertTrue(jwtUtil.validateToken(token));
    }

    @Test
    void shortKey_rejectedInsteadOfPadded() {
        ReflectionTestUtils.setField(jwtUtil, "secretKey", "too-short");
        assertThrows(IllegalStateException.class, () -> jwtUtil.generateToken(1L, 0));
    }

    @Test
    void tokenFromOtherKey_invalid() {
        String token = jwtUtil.generateToken(42L, 0);
        ReflectionTestUtils.setField(jwtUtil, "secretKey", "another-secret-key-for-jwt-util-tests-32b");
        assertFalse(jwtUtil.validateToken(token));
    }
}

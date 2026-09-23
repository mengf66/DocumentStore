package com.feng.documentstore.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.api.R;
import com.feng.documentstore.common.ErrorCode;
import com.feng.documentstore.enums.AccountStatus;
import com.feng.documentstore.mapper.UserMapper;
import com.feng.documentstore.model.domain.User;
import com.feng.documentstore.model.response.SafetyUser;
import com.feng.documentstore.service.impl.UserServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserRegisterTest {

    @Mock
    private UserMapper userMapper;

    @InjectMocks
    private UserServiceImpl userService;

    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        ReflectionTestUtils.setField(userService, "userMapper", userMapper);
        ReflectionTestUtils.setField(userService, "passwordEncoder", passwordEncoder);
    }

    @Test
    void register_hashesPassword_setsActiveAndTokenVersionZero() {
        when(userMapper.selectOne(any(Wrapper.class))).thenReturn(null);
        when(userMapper.insert(any(User.class))).thenAnswer(invocation -> {
            User u = invocation.getArgument(0);
            u.setId(42L);
            return 1;
        });

        R<SafetyUser> result = userService.register("ext@example.com", "secret-pass", "Alice");

        assertEquals(0, result.getCode());
        SafetyUser body = result.getData();
        assertNotNull(body);
        assertEquals(42L, body.getId());
        assertEquals("ext@example.com", body.getStudentNumber());
        assertEquals("Alice", body.getName());
        assertNull(body.getToken());

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).insert(captor.capture());
        User saved = captor.getValue();
        assertEquals("ext@example.com", saved.getStudentNumber());
        assertEquals("Alice", saved.getName());
        assertEquals(AccountStatus.ACTIVE.name(), saved.getStatus());
        assertEquals(0, saved.getTokenVersion());
        assertTrue(saved.getPassword().startsWith("$2"));
        assertTrue(passwordEncoder.matches("secret-pass", saved.getPassword()));
        assertFalse("secret-pass".equals(saved.getPassword()));
    }

    @Test
    void register_duplicateStudentNumber_returnsConflict() {
        User existing = new User();
        existing.setId(1L);
        existing.setStudentNumber("dup-user");
        when(userMapper.selectOne(any(Wrapper.class))).thenReturn(existing);

        R<SafetyUser> result = userService.register("dup-user", "pass", "Bob");

        assertEquals(ErrorCode.CONFLICT.getCode(), result.getCode());
        verify(userMapper, never()).insert(any(User.class));
    }

    @Test
    void register_blankFields_returnsNullError() {
        R<SafetyUser> result = userService.register("", "pass", "Name");
        assertEquals(ErrorCode.NULL_ERROR.getCode(), result.getCode());
        verify(userMapper, never()).insert(any(User.class));
    }
}

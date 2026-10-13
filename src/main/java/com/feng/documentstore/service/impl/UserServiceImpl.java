package com.feng.documentstore.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.api.R;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.feng.documentstore.common.ErrorCode;
import com.feng.documentstore.common.LoginConstants;
import com.feng.documentstore.enums.AccountStatus;
import com.feng.documentstore.mapper.UserMapper;
import com.feng.documentstore.model.domain.User;
import com.feng.documentstore.model.response.SafetyUser;
import com.feng.documentstore.service.UserService;
import com.feng.documentstore.utils.JwtUtil;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.Date;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * @author Lenovo
 * @description 针对表【user】的数据库操作Service实现
 * @createDate 2026-01-29 21:46:34
 */
@Service
public class UserServiceImpl extends ServiceImpl<UserMapper, User>
        implements UserService {

    @Value("${login.retry-time}")
    private int retryTimes;

    @Autowired
    private UserMapper userMapper;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Override
    public R<SafetyUser> register(String studentNumber, String password, String name) {
        if (StringUtils.isAnyEmpty(studentNumber, password, name)) {
            return R.failed(ErrorCode.NULL_ERROR);
        }

        LambdaQueryWrapper<User> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(User::getStudentNumber, studentNumber);
        if (userMapper.selectOne(queryWrapper) != null) {
            return R.failed(ErrorCode.CONFLICT);
        }

        User user = new User();
        user.setStudentNumber(studentNumber);
        user.setPassword(passwordEncoder.encode(password));
        user.setName(name);
        user.setStatus(AccountStatus.ACTIVE.name());
        user.setTokenVersion(0);
        Date now = new Date();
        user.setCreateTime(now);
        user.setUpdateTime(now);
        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException e) {
            // uk_user_student_number: concurrent register with the same login name
            return R.failed(ErrorCode.CONFLICT);
        }

        SafetyUser safetyUser = BeanUtil.copyProperties(user, SafetyUser.class);
        return R.ok(safetyUser);
    }

    @Override
    public R<Void> changePassword(Long userId, String oldPassword, String newPassword) {
        if (userId == null || StringUtils.isAnyEmpty(oldPassword, newPassword)) {
            return R.failed(ErrorCode.NULL_ERROR);
        }
        User user = userMapper.selectById(userId);
        if (user == null) {
            return R.failed(ErrorCode.UNAUTHORIZED);
        }
        // matchesPassword may rewrite user.password for plaintext upgrade; the new hash replaces it anyway.
        if (!matchesPassword(user, oldPassword)) {
            return R.failed(ErrorCode.USER_PASSWORD_ERROR);
        }
        userMapper.updatePasswordAndBumpTokenVersion(userId, passwordEncoder.encode(newPassword));
        return R.ok(null);
    }

    @Override
    public R<Void> logoutAll(Long userId) {
        if (userId == null) {
            return R.failed(ErrorCode.NULL_ERROR);
        }
        userMapper.bumpTokenVersion(userId);
        return R.ok(null);
    }

    @Override
    public R<SafetyUser> login(String studentNumber, String password, String securityCode) {
        if (StringUtils.isAnyEmpty(studentNumber, password, securityCode)) {
            return R.failed(ErrorCode.NULL_ERROR);
        }

        String retryRedisKey = LoginConstants.LOGIN_RETRY_TIMES + studentNumber;
        int times = 0;
        if (stringRedisTemplate.hasKey(retryRedisKey)) {
            times = Integer.parseInt(Objects.requireNonNull(stringRedisTemplate.opsForValue().get(retryRedisKey)));
        }
        if (times >= retryTimes) {
            return R.failed(ErrorCode.USER_LOCKED_FOR_RETRY);
        }

        String securityCodeRedisKey = LoginConstants.SECURITY_CODE + studentNumber;
        if (!stringRedisTemplate.hasKey(securityCodeRedisKey)) {
            return R.failed(ErrorCode.USER_SECURITY_CODE_ERROR);
        }
        if (!StringUtils.equals(securityCode, stringRedisTemplate.opsForValue().get(securityCodeRedisKey))) {
            return R.failed(ErrorCode.USER_SECURITY_CODE_ERROR);
        }

        LambdaQueryWrapper<User> queryWrapper = new LambdaQueryWrapper<User>();
        queryWrapper.eq(User::getStudentNumber, studentNumber);
        User user = userMapper.selectOne(queryWrapper);
        if (user == null) {
            updateRetryTimes(studentNumber, times);
            return R.failed(ErrorCode.USER_UNEXIST);
        }

        if (!AccountStatus.ACTIVE.name().equals(user.getStatus())) {
            return R.failed(ErrorCode.FORBIDDEN);
        }

        if (!matchesPassword(user, password)) {
            updateRetryTimes(studentNumber, times);
            return R.failed(ErrorCode.USER_PASSWORD_ERROR);
        }

        stringRedisTemplate.delete(retryRedisKey);

        ensureTokenVersion(user);

        user.setLastLoginTime(user.getLatestLoginTime());
        user.setLastLoginIp(user.getLatestLoginIp());
        user.setLatestLoginTime(new Date());
        user.setLatestLoginIp("127.0.0.1");
        userMapper.updateById(user);

        String token = jwtUtil.generateToken(user.getId(), user.getTokenVersion());

        SafetyUser safetyUser = BeanUtil.copyProperties(user, SafetyUser.class);
        safetyUser.setToken(token);

        System.out.println("[Login Success] User: " + studentNumber + " logged in at " + new Date());

        return R.ok(safetyUser);
    }

    /**
     * BCrypt match; one-time plaintext upgrade only when stored value is not a BCrypt hash.
     * On plaintext success, sets user.password to BCrypt hash (caller persists).
     */
    public boolean matchesPassword(User user, String rawPassword) {
        String stored = user.getPassword();
        if (stored == null || rawPassword == null) {
            return false;
        }
        if (isBcryptHash(stored)) {
            try {
                return passwordEncoder.matches(rawPassword, stored);
            } catch (IllegalArgumentException e) {
                return false;
            }
        }
        if (stored.equals(rawPassword)) {
            user.setPassword(passwordEncoder.encode(rawPassword));
            return true;
        }
        return false;
    }

    /** Persistable default so JWT claim and DB agree when token_version was null. */
    public static void ensureTokenVersion(User user) {
        if (user.getTokenVersion() == null) {
            user.setTokenVersion(0);
        }
    }

    static boolean isBcryptHash(String stored) {
        return stored.startsWith("$2a$")
                || stored.startsWith("$2b$")
                || stored.startsWith("$2y$");
    }

    public void updateRetryTimes(String studentNumber, int times) {
        times++;
        String retryRedisKey = LoginConstants.LOGIN_RETRY_TIMES + studentNumber;
        stringRedisTemplate.opsForValue().set(retryRedisKey, String.valueOf(times), 3600, TimeUnit.SECONDS);
    }
}

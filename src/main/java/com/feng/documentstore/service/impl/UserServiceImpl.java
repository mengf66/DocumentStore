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

    /**
     * 盐值，混淆密码
     */
    @Value("${login.secret-salt}")
    private String salt;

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

        user.setLastLoginTime(user.getLatestLoginTime());
        user.setLastLoginIp(user.getLatestLoginIp());
        user.setLatestLoginTime(new Date());
        user.setLatestLoginIp("127.0.0.1");
        userMapper.updateById(user);

        int tokenVersion = user.getTokenVersion() == null ? 0 : user.getTokenVersion();
        String token = jwtUtil.generateToken(user.getId(), tokenVersion);

        SafetyUser safetyUser = BeanUtil.copyProperties(user, SafetyUser.class);
        safetyUser.setToken(token);

        System.out.println("[Login Success] User: " + studentNumber + " logged in at " + new Date());

        return R.ok(safetyUser);
    }

    /**
     * BCrypt match; one-time plaintext upgrade when stored password is still plain.
     * On plaintext success, sets user.password to BCrypt hash (caller persists).
     */
    public boolean matchesPassword(User user, String rawPassword) {
        String stored = user.getPassword();
        if (stored == null || rawPassword == null) {
            return false;
        }
        try {
            if (passwordEncoder.matches(rawPassword, stored)) {
                return true;
            }
        } catch (IllegalArgumentException ignored) {
            // stored value is not a valid BCrypt hash; fall through to plaintext upgrade
        }
        if (stored.equals(rawPassword)) {
            user.setPassword(passwordEncoder.encode(rawPassword));
            return true;
        }
        return false;
    }

    public void updateRetryTimes(String studentNumber, int times) {
        times++;
        String retryRedisKey = LoginConstants.LOGIN_RETRY_TIMES + studentNumber;
        stringRedisTemplate.opsForValue().set(retryRedisKey, String.valueOf(times), 3600, TimeUnit.SECONDS);
    }
}

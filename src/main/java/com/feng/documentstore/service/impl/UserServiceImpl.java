package com.feng.documentstore.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.api.R;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.feng.documentstore.common.ErrorCode;
import com.feng.documentstore.common.LoginConstants;
import com.feng.documentstore.model.domain.User;
import com.feng.documentstore.model.response.SafetyUser;
import com.feng.documentstore.service.UserService;
import com.feng.documentstore.mapper.UserMapper;
import com.feng.documentstore.utils.JwtUtil;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.Objects;

/**
* @author Lenovo
* @description 针对表【user】的数据库操作Service实现
* @createDate 2026-01-29 21:46:34
*/
@Service
public class UserServiceImpl extends ServiceImpl<UserMapper, User>
    implements UserService{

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
    private org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;

    @Override
    public R<SafetyUser> login(String studentNumber, String password, String securityCode) {
        if (StringUtils.isAnyEmpty(studentNumber, password, securityCode)) {
            return R.failed(ErrorCode.NULL_ERROR);
        }

        //重试次数检验
        String retryRedisKey = LoginConstants.LOGIN_RETRY_TIMES + studentNumber;
        int times = 0;
        if (stringRedisTemplate.hasKey(retryRedisKey)) {
            times = Integer.parseInt(Objects.requireNonNull(stringRedisTemplate.opsForValue().get(retryRedisKey)));
        }
        if (times >= retryTimes) {
            return R.failed(ErrorCode.USER_LOCKED_FOR_RETRY);
        }

        //验证码校验
        String securityCodeRedisKey = LoginConstants.SECURITY_CODE + studentNumber;
        if (!stringRedisTemplate.hasKey(securityCodeRedisKey)) {
            return R.failed(ErrorCode.USER_SECURITY_CODE_ERROR);
        }
        if (!StringUtils.equals(securityCode, stringRedisTemplate.opsForValue().get(securityCodeRedisKey))) {
            return R.failed(ErrorCode.USER_SECURITY_CODE_ERROR);
        }

//        存在校验
        LambdaQueryWrapper<User> queryWrapper = new LambdaQueryWrapper<User>();
        queryWrapper.eq(User::getStudentNumber, studentNumber);
        User user = userMapper.selectOne(queryWrapper);
        if (user == null) {
            updateRetryTimes(studentNumber, times);
            return R.failed(ErrorCode.USER_UNEXIST);
        }

        if (!user.getPassword().equals(password)) {
            updateRetryTimes(studentNumber, times);
            return R.failed(ErrorCode.USER_PASSWORD_ERROR);
        }

        // 登录成功，清除重试次数
        stringRedisTemplate.delete(retryRedisKey);

        // 更新用户的登录信息
        user.setLastLoginTime(user.getLatestLoginTime());
        user.setLastLoginIp(user.getLatestLoginIp());
        user.setLatestLoginTime(new Date());
        // 这里应该从请求中获取真实IP，暂时使用固定值
        user.setLatestLoginIp("127.0.0.1");
        userMapper.updateById(user);

        // 生成JWT token
        String token = jwtUtil.generateToken(studentNumber);

        // 构建返回的用户信息
        SafetyUser safetyUser = BeanUtil.copyProperties(user, SafetyUser.class);
        // 设置token到返回对象中
        safetyUser.setToken(token);

        // 记录登录成功日志
        System.out.println("[Login Success] User: " + studentNumber + " logged in at " + new Date());

        return R.ok(safetyUser);
    }

    public void updateRetryTimes(String studentNumber, int times) {
        times++;
        String retryRedisKey = LoginConstants.LOGIN_RETRY_TIMES + studentNumber;
        // 设置重试次数，过期时间1小时
        stringRedisTemplate.opsForValue().set(retryRedisKey, String.valueOf(times), 3600, java.util.concurrent.TimeUnit.SECONDS);
    }
}





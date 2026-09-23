package com.feng.documentstore.interceptor;

import com.feng.documentstore.enums.AccountStatus;
import com.feng.documentstore.mapper.UserMapper;
import com.feng.documentstore.model.domain.User;
import com.feng.documentstore.utils.JwtUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

@Component
public class JwtInterceptor implements HandlerInterceptor {

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private UserMapper userMapper;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        String token = request.getHeader("Authorization");
        if (token != null && token.startsWith("Bearer ")) {
            token = token.substring(7);

            if (jwtUtil.validateToken(token)) {
                Long userId = jwtUtil.getUserId(token);
                int tv = jwtUtil.getTokenVersion(token);
                User user = userMapper.selectById(userId);
                if (user != null
                        && AccountStatus.ACTIVE.name().equals(user.getStatus())
                        && effectiveTokenVersion(user.getTokenVersion()) == tv) {
                    request.setAttribute("userId", userId);
                    return true;
                }
            }
        }

        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json");
        response.getWriter().write("{\"code\": 401, \"message\": \"Unauthorized: Invalid or expired token\"}");
        return false;
    }

    /** Null DB token_version is treated as 0 (matches login minting). */
    public static int effectiveTokenVersion(Integer tokenVersion) {
        return tokenVersion == null ? 0 : tokenVersion;
    }

    @Override
    public void postHandle(HttpServletRequest request, HttpServletResponse response, Object handler, ModelAndView modelAndView) throws Exception {
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) throws Exception {
    }
}

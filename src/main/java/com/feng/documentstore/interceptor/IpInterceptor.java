package com.feng.documentstore.interceptor;

import com.feng.documentstore.utils.IpUtil;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.List;

/**
 * IP拦截器，用于获取请求IP并拦截不合理的IP
 */
@Component
public class IpInterceptor implements HandlerInterceptor {

    @Value("${ip.blacklist:}")
    private List<String> ipBlacklist;

    @Value("${ip.enabled:false}")
    private boolean ipEnabled;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        // 如果IP拦截功能未启用，直接通过
        if (!ipEnabled) {
            return true;
        }

        // 获取请求的真实IP
        String clientIp = IpUtil.getRealIp(request);
        System.out.println("[IpInterceptor] Request from IP: " + clientIp);

        // 检查IP是否在黑名单中
        if (ipBlacklist != null && ipBlacklist.contains(clientIp)) {
            // IP在黑名单中，返回403禁止访问
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("application/json");
            response.getWriter().write("{\"code\": 403, \"message\": \"Forbidden: Your IP address is blocked\"}");
            return false;
        }

        // IP不在黑名单中，继续处理请求
        return true;
    }

    @Override
    public void postHandle(HttpServletRequest request, HttpServletResponse response, Object handler, ModelAndView modelAndView) throws Exception {
        // 可以添加请求处理后的逻辑
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) throws Exception {
        // 可以添加请求完成后的逻辑
    }
}

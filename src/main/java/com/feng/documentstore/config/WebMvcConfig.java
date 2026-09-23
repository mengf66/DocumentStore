package com.feng.documentstore.config;

import com.feng.documentstore.interceptor.IpInterceptor;
import com.feng.documentstore.interceptor.JwtInterceptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    @Autowired
    private JwtInterceptor jwtInterceptor;

    @Autowired
    private IpInterceptor ipInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 注册IP拦截器（顺序1）
        registry.addInterceptor(ipInterceptor)
                .addPathPatterns("/**") // 拦截所有请求
                .order(1); // 先执行IP拦截

        // 注册JWT拦截器（顺序2）。只放行 L1；/share/claim/** 必须登录，由拦截器 401。
        registry.addInterceptor(jwtInterceptor)
                .addPathPatterns("/**") // 拦截所有请求
                .excludePathPatterns("/user/login", "/user/register", "/share/public/**")
                .order(2); // 后执行JWT拦截
    }
}

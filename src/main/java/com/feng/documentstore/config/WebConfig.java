package com.feng.documentstore.config;

import com.feng.documentstore.filter.XssFilter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Web配置类，用于注册过滤器等
 */
@Configuration
public class WebConfig {

    /**
     * 注册XSS过滤器
     */
    @Bean
    public FilterRegistrationBean<XssFilter> xssFilterRegistrationBean() {
        FilterRegistrationBean<XssFilter> registrationBean = new FilterRegistrationBean<>();
        registrationBean.setFilter(new XssFilter());
        registrationBean.addUrlPatterns("/*"); // 拦截所有请求
        registrationBean.setName("xssFilter");
        registrationBean.setOrder(1); // 设置过滤器顺序，数字越小优先级越高
        return registrationBean;
    }
}

package com.feng.documentstore.filter;

import com.feng.documentstore.utils.XssUtil;
import javax.servlet.*;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletRequestWrapper;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * XSS攻击防护过滤器
 */
public class XssFilter implements Filter {

    @Override
    public void init(FilterConfig filterConfig) throws ServletException {
        // 初始化逻辑
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain) throws IOException, ServletException {
        // 使用XssHttpServletRequestWrapper包装请求，过滤XSS攻击代码
        XssHttpServletRequestWrapper xssRequest = new XssHttpServletRequestWrapper((HttpServletRequest) request);
        // 将包装后的请求传递给下一个过滤器或处理器
        chain.doFilter(xssRequest, response);
    }

    @Override
    public void destroy() {
        // 销毁逻辑
    }

    /**
     * 自定义HttpServletRequestWrapper，用于过滤XSS攻击代码
     */
    private static class XssHttpServletRequestWrapper extends HttpServletRequestWrapper {

        public XssHttpServletRequestWrapper(HttpServletRequest request) {
            super(request);
        }

        @Override
        public String getParameter(String name) {
            String value = super.getParameter(name);
            return (String) XssUtil.filterXss(value);
        }

        @Override
        public String[] getParameterValues(String name) {
            String[] values = super.getParameterValues(name);
            if (values != null) {
                for (int i = 0; i < values.length; i++) {
                    values[i] = (String) XssUtil.filterXss(values[i]);
                }
            }
            return values;
        }

        @Override
        public Map<String, String[]> getParameterMap() {
            Map<String, String[]> parameterMap = super.getParameterMap();
            Map<String, String[]> filteredMap = new HashMap<>();
            
            if (parameterMap != null) {
                Set<Map.Entry<String, String[]>> entries = parameterMap.entrySet();
                for (Map.Entry<String, String[]> entry : entries) {
                    String[] values = entry.getValue();
                    if (values != null) {
                        String[] filteredValues = new String[values.length];
                        for (int i = 0; i < values.length; i++) {
                            filteredValues[i] = (String) XssUtil.filterXss(values[i]);
                        }
                        filteredMap.put(entry.getKey(), filteredValues);
                    } else {
                        filteredMap.put(entry.getKey(), values);
                    }
                }
            }
            
            return filteredMap;
        }

        @Override
        public String getHeader(String name) {
            String value = super.getHeader(name);
            return (String) XssUtil.filterXss(value);
        }
    }
}

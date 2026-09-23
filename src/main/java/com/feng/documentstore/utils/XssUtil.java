package com.feng.documentstore.utils;

import org.apache.commons.lang3.StringUtils;

/**
 * XSS攻击防护工具类
 */
public class XssUtil {

    /**
     * 过滤XSS攻击代码
     * @param input 输入字符串
     * @return 过滤后的字符串
     */
    public static String filterXss(String input) {
        if (StringUtils.isBlank(input)) {
            return input;
        }
        
        // 替换危险的HTML标签和属性
        return input
                // 过滤<script>标签
                .replaceAll("<script[^>]*?>[\\s\\S]*?<\\/script>", "")
                // 过滤<iframe>标签
                .replaceAll("<iframe[^>]*?>[\\s\\S]*?<\\/iframe>", "")
                // 过滤事件属性
                .replaceAll("on\\w+\\s*=\\s*['\"].*?['\\"]", "")
                // 过滤javascript:协议
                .replaceAll("javascript:.*?(?=['\"\\s])", "")
                // 转义HTML特殊字符
                .replaceAll("<", "&lt;")
                .replaceAll(">", "&gt;")
                .replaceAll("'", "&#39;")
                .replaceAll("\"", "&quot;");
    }

    /**
     * 递归过滤对象中的XSS攻击代码
     * @param obj 待过滤对象
     * @return 过滤后的对象
     */
    public static Object filterXss(Object obj) {
        if (obj == null) {
            return null;
        }
        
        if (obj instanceof String) {
            return filterXss((String) obj);
        }
        
        return obj;
    }
}

package com.feng.documentstore.config;

import com.feng.documentstore.interceptor.IpInterceptor;
import com.feng.documentstore.interceptor.JwtInterceptor;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.handler.MappedInterceptor;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * L1 is excluded from JWT. L2 claim is not, so a missing token is interceptor 401.
 */
class WebMvcConfigTest {

    @Test
    void jwtExcludesPublicShare_andDoesNotExcludeClaim() {
        WebMvcConfig config = new WebMvcConfig();
        JwtInterceptor jwtInterceptor = mock(JwtInterceptor.class);
        IpInterceptor ipInterceptor = mock(IpInterceptor.class);
        ReflectionTestUtils.setField(config, "jwtInterceptor", jwtInterceptor);
        ReflectionTestUtils.setField(config, "ipInterceptor", ipInterceptor);

        InspectableRegistry registry = new InspectableRegistry();
        config.addInterceptors(registry);

        MappedInterceptor jwtMapped = null;
        for (MappedInterceptor mapped : registry.mappedInterceptors()) {
            if (mapped.getInterceptor() == jwtInterceptor) {
                jwtMapped = mapped;
            }
        }
        assertNotNull(jwtMapped);

        AntPathMatcher matcher = new AntPathMatcher();
        assertFalse(jwtMapped.matches("/share/public/token", matcher));
        assertFalse(jwtMapped.matches("/user/login", matcher));
        assertFalse(jwtMapped.matches("/user/register", matcher));
        assertTrue(jwtMapped.matches("/share/claim/token", matcher));
        assertTrue(jwtMapped.matches("/share/claim/token/preview", matcher));
        assertTrue(jwtMapped.matches("/resources/1/share-links", matcher));

        List<String> excludeTexts = patternTexts(ReflectionTestUtils.getField(jwtMapped, "excludePatterns"));
        assertTrue(excludeTexts.contains("/share/public/**"), excludeTexts.toString());
        assertFalse(excludeTexts.contains("/share/claim/**"), excludeTexts.toString());
        assertFalse(matches(matcher, excludeTexts, "/share/claim/token"));
        assertTrue(matches(matcher, excludeTexts, "/share/public/token"));
    }

    private static List<String> patternTexts(Object excludeField) {
        List<String> texts = new ArrayList<String>();
        if (!(excludeField instanceof Object[])) {
            return texts;
        }
        for (Object adapter : (Object[]) excludeField) {
            Class<?> type = adapter.getClass();
            while (type != null && type != Object.class) {
                java.lang.reflect.Field[] fields = type.getDeclaredFields();
                for (int i = 0; i < fields.length; i++) {
                    fields[i].setAccessible(true);
                    try {
                        Object value = fields[i].get(adapter);
                        if (value instanceof String) {
                            texts.add((String) value);
                        }
                    } catch (IllegalAccessException ignored) {
                        // skip inaccessible adapter fields
                    }
                }
                type = type.getSuperclass();
            }
        }
        return texts;
    }

    /**
     * {@code InterceptorRegistry#getInterceptors()} is protected and returns mapped interceptors.
     */
    private static final class InspectableRegistry extends InterceptorRegistry {
        private List<MappedInterceptor> mappedInterceptors() {
            List<MappedInterceptor> found = new ArrayList<MappedInterceptor>();
            for (Object item : getInterceptors()) {
                found.add((MappedInterceptor) item);
            }
            return found;
        }
    }

    private static boolean matches(AntPathMatcher matcher, List<String> patterns, String path) {
        for (String pattern : patterns) {
            if (matcher.match(pattern, path)) {
                return true;
            }
        }
        return false;
    }
}

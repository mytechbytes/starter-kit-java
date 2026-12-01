package com.mytechbytes.starterkit.config;

import com.mytechbytes.starterkit.common.access.AccessInterceptor;
import com.mytechbytes.starterkit.common.web.BodyLimitFilter;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** What every address passes through, once the address is known. */
@Configuration(proxyBeanMethods = false)
class WebConfig implements WebMvcConfigurer {

    private final AccessInterceptor access;
    private final BodyLimitFilter bodyLimit;

    WebConfig(AccessInterceptor access, BodyLimitFilter bodyLimit) {
        this.access = access;
        this.bodyLimit = bodyLimit;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(access);
        registry.addInterceptor(bodyLimit);
    }
}

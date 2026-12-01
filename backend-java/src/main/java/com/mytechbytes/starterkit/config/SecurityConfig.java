package com.mytechbytes.starterkit.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Spring Security carries who is calling. What each address asks of them is declared on the address and held by
 * {@code AccessInterceptor}, which closes any address that declares nothing; so the chain here lets requests through to
 * it. Its own defences against other sites and its headers are replaced by this application's filters.
 */
@Configuration(proxyBeanMethods = false)
class SecurityConfig {

    /** The worker and seed commands answer nobody, and have no chain. */
    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    SecurityFilterChain filterChain(HttpSecurity http) {
        return http
                .csrf(AbstractHttpConfigurer::disable) // CrossOriginFilter
                .headers(AbstractHttpConfigurer::disable) // SecurityHeadersFilter
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests.anyRequest().permitAll()) // AccessInterceptor
                .build();
    }

    /** Nobody signs in through Spring's own means, and no user with a made-up password is created for it. */
    @Bean
    AuthenticationManager authenticationManager() {
        return authentication -> {
            throw new AuthenticationServiceException("signing in is not done this way");
        };
    }
}

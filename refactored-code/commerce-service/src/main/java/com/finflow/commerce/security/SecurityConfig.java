package com.finflow.commerce.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.commerce.exception.Problems;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Stateless JWT (identity JWKS) security with permission-based authorisation (blueprint section 3):
 * <ul>
 *   <li>{@code /api/v1/merchant/**}: {@code commerce:merchant} (org membership is still checked in services)</li>
 *   <li>other {@code /api/v1/**}: GET needs {@code commerce:read}, mutations need {@code commerce:write}</li>
 *   <li>{@code admin:all} satisfies every rule; services also skip seller-scope checks for it</li>
 * </ul>
 * Guarded local mode supplies a fixed principal through the same filter; permissions and ownership still run.
 */
@Configuration
@EnableWebSecurity
@EnableConfigurationProperties(CommerceSecurityProperties.class)
public class SecurityConfig {

    static final String READ = "commerce:read";
    static final String WRITE = "commerce:write";
    static final String MERCHANT = "commerce:merchant";
    static final String ADMIN = CallerContext.ADMIN_ALL;

    private final JwtAuthFilter jwtAuthFilter;
    private final ObjectMapper objectMapper;

    public SecurityConfig(JwtAuthFilter jwtAuthFilter, ObjectMapper objectMapper) {
        this.jwtAuthFilter = jwtAuthFilter;
        this.objectMapper = objectMapper;
    }

    /**
     * The security chain owns this filter's order and SecurityContext lifecycle; disable its separate servlet
     * registration so it does not also run outside the chain.
     */
    @Bean
    FilterRegistrationBean<JwtAuthFilter> jwtFilterRegistration(JwtAuthFilter filter) {
        FilterRegistrationBean<JwtAuthFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .cors(Customizer.withDefaults())
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info",
                                "/actuator/prometheus").permitAll()
                        .requestMatchers("/v3/api-docs", "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**")
                        .permitAll()
                        .requestMatchers("/actuator/**").hasAuthority(ADMIN)
                        .requestMatchers("/api/v1/merchant/**").hasAnyAuthority(MERCHANT, ADMIN)
                        .requestMatchers(HttpMethod.GET, "/api/v1/**").hasAnyAuthority(READ, ADMIN)
                        .requestMatchers(HttpMethod.POST, "/api/v1/**").hasAnyAuthority(WRITE, ADMIN)
                        .requestMatchers(HttpMethod.PUT, "/api/v1/**").hasAnyAuthority(WRITE, ADMIN)
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/**").hasAnyAuthority(WRITE, ADMIN)
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/**").hasAnyAuthority(WRITE, ADMIN)
                        .anyRequest().authenticated()
                )
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) ->
                                Problems.write(objectMapper, response, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
                                        "Valid Bearer access token required", request.getRequestURI()))
                        .accessDeniedHandler((request, response, accessDeniedException) ->
                                Problems.write(objectMapper, response, HttpStatus.FORBIDDEN, "FORBIDDEN",
                                        "Missing required permission", request.getRequestURI()))
                )
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }
}

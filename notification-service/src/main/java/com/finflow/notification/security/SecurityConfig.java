package com.finflow.notification.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.notification.config.NotificationProperties;
import com.finflow.notification.exception.ProblemDetails;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import java.io.IOException;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final JwtAuthFilter jwtAuthFilter;
    private final NotificationProperties notificationProperties;
    private final ObjectMapper objectMapper;

    public SecurityConfig(
            JwtAuthFilter jwtAuthFilter,
            NotificationProperties notificationProperties,
            ObjectMapper objectMapper
    ) {
        this.jwtAuthFilter = jwtAuthFilter;
        this.notificationProperties = notificationProperties;
        this.objectMapper = objectMapper;
    }

    @Bean
    FilterRegistrationBean<JwtAuthFilter> jwtFilterRegistration(JwtAuthFilter filter) {
        FilterRegistrationBean<JwtAuthFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        String readPermission = notificationProperties.getReadPermission();
        String writePermission = notificationProperties.getWritePermission();
        String adminPermission = notificationProperties.getAdminPermission();

        http
                .csrf(csrf -> csrf.disable())
                .cors(Customizer.withDefaults())
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(
                                "/actuator/health/**",
                                "/actuator/info",
                                "/actuator/prometheus",
                                "/v3/api-docs/**",
                                "/swagger-ui.html",
                                "/swagger-ui/**",
                                "/error"
                        ).permitAll()
                        .requestMatchers("/api/v1/admin/**").hasAuthority(adminPermission)
                        .requestMatchers(HttpMethod.GET, "/api/v1/notifications/**").hasAuthority(readPermission)
                        .requestMatchers(HttpMethod.GET, "/api/v1/notifications").hasAuthority(readPermission)
                        .requestMatchers(HttpMethod.POST, "/api/v1/notifications/**").hasAuthority(writePermission)
                        .requestMatchers(HttpMethod.PUT, "/api/v1/notifications/**").hasAuthority(writePermission)
                        .anyRequest().authenticated()
                )
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) -> writeProblem(
                                response, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Valid Bearer access token required"))
                        .accessDeniedHandler((request, response, accessDeniedException) -> writeProblem(
                                response, HttpStatus.FORBIDDEN, "FORBIDDEN", "Missing required permission"))
                )
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    private void writeProblem(HttpServletResponse response, HttpStatus status, String code, String detail)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), ProblemDetails.of(status, code, detail));
    }
}

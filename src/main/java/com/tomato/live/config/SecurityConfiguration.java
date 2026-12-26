package com.tomato.live.config;

import com.tomato.live.common.api.ApiErrorWriter;
import com.tomato.live.identity.application.JwtAuthenticationFilter;
import com.tomato.live.identity.application.JpaUserDetailsService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableMethodSecurity
public class SecurityConfiguration {

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtAuthenticationFilter jwtAuthenticationFilter,
            AuthenticationProvider authenticationProvider,
            ApiErrorWriter errorWriter,
            @Value("${app.evaluation.enabled:false}") boolean evaluationEnabled) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> {})
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authenticationProvider(authenticationProvider)
                .authorizeHttpRequests(authorize -> {
                    authorize.requestMatchers("/api/v1/auth/register", "/api/v1/auth/login",
                            "/api/payments/webhook", "/docs", "/docs/**", "/swagger-ui/**", "/api-docs/**",
                            "/actuator/health", "/actuator/health/**")
                            .permitAll();
                    if (evaluationEnabled) {
                        authorize.requestMatchers("/api/eval/actors").permitAll();
                    } else {
                        authorize.requestMatchers("/api/eval/**").denyAll();
                    }
                    authorize.requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                            .requestMatchers("/api/v1/restaurant/**").hasRole("RESTAURANT")
                            .requestMatchers("/api/v1/rider/**").hasRole("RIDER")
                            .requestMatchers("/api/riders/*/offers").hasAnyRole("RIDER", "ADMIN")
                            .requestMatchers("/api/riders/*/offers/*/accept").hasRole("RIDER")
                            .requestMatchers("/api/riders/*/location").hasAnyRole("RIDER", "ADMIN")
                            .requestMatchers("/api/v1/customer/**").hasRole("CUSTOMER")
                            .anyRequest().authenticated();
                })
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, exception) -> errorWriter.write(
                                request, response, HttpStatus.UNAUTHORIZED.value(),
                                "Unauthorized", "Authentication is required"))
                        .accessDeniedHandler((request, response, exception) -> errorWriter.write(
                                request, response, HttpStatus.FORBIDDEN.value(),
                                "Forbidden", "You do not have permission to access this resource")))
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    public AuthenticationProvider authenticationProvider(JpaUserDetailsService userDetailsService,
                                                          PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
        provider.setUserDetailsService(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return provider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration)
            throws Exception {
        return configuration.getAuthenticationManager();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }
}
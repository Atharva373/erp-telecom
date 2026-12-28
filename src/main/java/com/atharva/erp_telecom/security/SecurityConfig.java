package com.atharva.erp_telecom.security;


import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/*
    Purpose of a @Configuration annotation:
        - This class contains methods (@Bean) that define how to create and configure objects, and those objects should be managed by the Spring container.

    Advantages:
        - Spring sees @Configuration → it scans the class during startup.
        - For every method annotated with @Bean, it calls the method once and registers the returned object in the ApplicationContext.
        - Later, when something requests PasswordEncoder or MyService, Spring provides the already-created bean.

    Key differences between @Component and @Configuration:
        - @Component → marks a class as a candidate for component scanning (Spring instantiates it automatically).
        - @Configuration → is specifically for defining bean factories via methods.

    Use the @Bean annotation for those methods who serve a generic purpose e.g. Password Generation, Standard Services, etc.

 */

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtFilter;
    public SecurityConfig(JwtAuthenticationFilter jwtFilter) {
        this.jwtFilter = jwtFilter;
    }

    /*
         Using this as a Bean which store this in the application context. The pre-rendered PasswordEncoder object will
         help to call the encode(CharSequence rawPassword) method which will convert the raw password to an encrypted password
     */

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }
    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable) // disable CSRF for APIs
                .authorizeHttpRequests(auth -> auth
                        // allow register/login without token
                        .requestMatchers("/users/register", "/users/login", "/swagger-ui.html", "/swagger-ui/**",
                                "/v3/api-docs/**").permitAll()
                        // protect everything else
                        .anyRequest().authenticated()
                )
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // No token at all is 401 (who are you?), not Spring Security's default 403 (you may not).
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);// stateless


        return http.build();
    }

    // Removed the explicitly added provider
}

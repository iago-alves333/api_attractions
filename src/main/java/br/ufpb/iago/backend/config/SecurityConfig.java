package br.ufpb.iago.backend.config;

import br.ufpb.iago.backend.security.JwtAuthenticationFilter;
import br.ufpb.iago.backend.security.RateLimitFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfigurationSource;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final CorsConfigurationSource corsConfigurationSource;
    private final RateLimitFilter rateLimitFilter;

    // Injetamos o bean do CorsConfig que você criou
    public SecurityConfig(JwtAuthenticationFilter jwtAuthenticationFilter, CorsConfigurationSource corsConfigurationSource, RateLimitFilter rateLimitFilter) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
        this.corsConfigurationSource = corsConfigurationSource;
        this.rateLimitFilter = rateLimitFilter;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                // Habilita o CORS usando as regras do seu CorsConfig
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                )
                .authorizeHttpRequests(auth -> auth
                        // Infraestrutura
                        .requestMatchers("/error").permitAll()
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/prometheus").permitAll()

                        // Autenticação: apenas register, login e refresh são públicos
                        .requestMatchers("/api/v1/auth/register").permitAll()
                        .requestMatchers("/api/v1/auth/login").permitAll()
                        .requestMatchers("/api/v1/auth/refresh").permitAll()

                        // Webhooks M2M: autenticação HMAC-SHA256 aplicada na borda pelo API Gateway (rede interna)
                        .requestMatchers(HttpMethod.POST, "/api/v1/webhooks/**").permitAll()

                        // Attractions: leitura pública, escrita restrita a GUIDE
                        .requestMatchers(HttpMethod.GET, "/api/v1/attractions/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/attractions/**").hasAnyRole("GUIDE", "ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/v1/attractions/**").hasAnyRole("GUIDE", "ADMIN")
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/attractions/**").hasAnyRole("GUIDE", "ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/attractions/**").hasAnyRole("GUIDE", "ADMIN")

                        // Reservations: confirm/complete é do GUIDE ou ADMIN, consulta de guia para GUIDE ou ADMIN, eventos para participantes/guia/admin, o resto para TOURIST ou ADMIN
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/reservations/*/confirm").hasAnyRole("GUIDE", "ADMIN")
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/reservations/*/complete").hasAnyRole("GUIDE", "ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/v1/reservations/*/events").hasAnyRole("TOURIST", "GUIDE", "ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/v1/reservations/*/payments").hasAnyRole("TOURIST", "GUIDE", "ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/v1/reservations/guide/**").hasAnyRole("GUIDE", "ADMIN")
                        .requestMatchers("/api/v1/reservations/**").hasAnyRole("TOURIST", "ADMIN")

                        // Reviews: leitura pública, escrita restrita a TOURIST
                        .requestMatchers(HttpMethod.GET, "/api/v1/reviews/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/reviews/**").hasRole("TOURIST")
                        .requestMatchers(HttpMethod.PUT, "/api/v1/reviews/**").hasRole("TOURIST")
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/reviews/**").hasRole("TOURIST")

                        // Guide Analytics: restrito a GUIDE e ADMIN
                        .requestMatchers("/api/v1/guide/**").hasAnyRole("GUIDE", "ADMIN")

                        // Notificações, preferências e autoatendimento LGPD (antes de /api/v1/users/** ADMIN)
                        .requestMatchers("/api/v1/users/me/notification-preferences").authenticated()
                        .requestMatchers("/api/v1/users/me/data-export").authenticated()
                        .requestMatchers("/api/v1/users/me/anonymize").authenticated()
                        .requestMatchers("/api/v1/notifications/mine").authenticated()

                        // Users & DLQ Admin: administração restrita
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/v1/users/**").hasRole("ADMIN")

                        // Qualquer outra rota exige autenticação
                        .anyRequest().authenticated()
                )
                .addFilterBefore(rateLimitFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }
}
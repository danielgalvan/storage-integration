package br.com.tasystorage.security;

import br.com.tasystorage.config.*;
import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.cors.*;

@Configuration
public class WebSecurity {
    @Bean
    Jackson2ObjectMapperBuilderCustomizer limits(StorageSettings settings) {
        return builder -> builder.postConfigurer(mapper -> {
            mapper.enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
            mapper.getFactory().setStreamReadConstraints(StreamReadConstraints.builder()
                    .maxStringLength(settings.maxRequestBytes()).maxDocumentLength(settings.maxRequestBytes())
                    .maxNameLength(256).maxNestingDepth(32).build());
        });
    }

    @Bean
    SecurityFilterChain api(HttpSecurity http, IntegrationRegistry registry, ObjectMapper mapper,
                            StorageSettings settings) throws Exception {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(settings.origins());
        cors.setAllowedMethods(List.of("GET", "POST", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Content-Type", "X-API-Key"));
        cors.setExposedHeaders(List.of("X-Request-ID"));
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", cors);
        return http.cors(c -> c.configurationSource(source))
                .csrf(c -> c.disable())
                .requestCache(c -> c.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new ApiKeyFilter(registry, mapper, settings), AnonymousAuthenticationFilter.class)
                .authorizeHttpRequests(a -> a
                    .requestMatchers("/actuator/health", "/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                    .requestMatchers("/api/**").authenticated()
                    .anyRequest().denyAll())
                .build();
    }
}

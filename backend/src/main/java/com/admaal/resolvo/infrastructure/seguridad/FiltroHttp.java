package com.admaal.resolvo.infrastructure.seguridad;

import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.OAuth2ProtectedResourceMetadataFilter;
import org.springframework.security.web.DefaultSecurityFilterChain;
import org.springframework.security.web.SecurityFilterChain;
import tools.jackson.databind.ObjectMapper;

@Configuration
public class FiltroHttp {

  @Bean
  SecurityFilterChain cadena(HttpSecurity http, ObjectMapper json) throws Exception {
    BearerTokenAuthenticationEntryPoint tokenInvalido = new BearerTokenAuthenticationEntryPoint();
    tokenInvalido.setResourceMetadataParameterResolver(peticion -> "");
    http.csrf(AbstractHttpConfigurer::disable)
        .sessionManagement(sesion -> sesion.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(
            auth ->
                auth.requestMatchers(HttpMethod.POST, "/api/sesion", "/api/sesion/refresh")
                    .permitAll()
                    .requestMatchers(HttpMethod.DELETE, "/api/sesion")
                    .permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/salud")
                    .permitAll()
                    .anyRequest()
                    .authenticated())
        .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> {}).authenticationEntryPoint(tokenInvalido))
        .exceptionHandling(
            errores ->
                errores.authenticationEntryPoint(
                    (request, response, ex) -> {
                      response.setStatus(401);
                      response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                      json.writeValue(response.getOutputStream(), Map.of("error", "no-autorizado"));
                    }));
    DefaultSecurityFilterChain cadena = http.build();
    // Spring Security 7 publica sin token /.well-known/oauth-protected-resource y no da opción para
    // apagarlo. La API no es un recurso OAuth para terceros: fuera el filtro y su anuncio.
    cadena.getFilters().removeIf(OAuth2ProtectedResourceMetadataFilter.class::isInstance);
    return cadena;
  }
}

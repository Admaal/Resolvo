package com.admaal.resolvo.infrastructure.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class ConfiguracionLimites implements WebMvcConfigurer {

  private final LimiteDeIa limiteDeIa;
  private final LimiteDeComentarios limiteDeComentarios;
  private final LimiteDeTickets limiteDeTickets;

  public ConfiguracionLimites(
      LimiteDeIa limiteDeIa,
      LimiteDeComentarios limiteDeComentarios,
      LimiteDeTickets limiteDeTickets) {
    this.limiteDeIa = limiteDeIa;
    this.limiteDeComentarios = limiteDeComentarios;
    this.limiteDeTickets = limiteDeTickets;
  }

  @Override
  public void addInterceptors(InterceptorRegistry registro) {
    registro
        .addInterceptor(limiteDeIa)
        .addPathPatterns(
            "/api/tickets/*/sugerencias",
            "/api/tickets/*/clasificaciones",
            "/api/conocimiento/reindexar");
    registro.addInterceptor(limiteDeComentarios).addPathPatterns("/api/tickets/*/comentarios");
    registro.addInterceptor(limiteDeTickets).addPathPatterns("/api/tickets");
  }
}

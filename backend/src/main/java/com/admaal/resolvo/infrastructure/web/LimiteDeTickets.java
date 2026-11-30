package com.admaal.resolvo.infrastructure.web;

import com.admaal.resolvo.application.Reloj;
import com.admaal.resolvo.domain.Limite;
import com.admaal.resolvo.infrastructure.FabricaDeLimites;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Limita por usuario cuantos tickets puede dar de alta por hora. Solo cuenta el alta (POST): listar
 * comparte la ruta y no gasta el limite.
 */
@Component
public class LimiteDeTickets implements HandlerInterceptor {

  private final Limite limite;
  private final Reloj reloj;

  public LimiteDeTickets(
      Reloj reloj,
      FabricaDeLimites limites,
      @Value("${resolvo.limites.tickets-por-hora:20}") int porHora) {
    this.reloj = reloj;
    this.limite = limites.crear("tickets", porHora, Duration.ofHours(1));
  }

  @Override
  public boolean preHandle(
      HttpServletRequest peticion, HttpServletResponse respuesta, Object manejador) {
    if (!"POST".equals(peticion.getMethod())) {
      return true;
    }
    var decision = limite.admitir(Actor.actual().id().valor().toString(), reloj.ahora());
    if (!decision.admitida()) {
      throw new DemasiadasPeticiones("demasiadas-peticiones", decision.reintentarEn());
    }
    return true;
  }
}

package com.admaal.resolvo.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.admaal.resolvo.application.SesionIniciada;
import com.admaal.resolvo.application.SesionesRefresh;
import com.admaal.resolvo.bootstrap.ResolvoApplication;
import com.admaal.resolvo.domain.BonoRefresh;
import com.admaal.resolvo.domain.CredencialesInvalidas;
import com.admaal.resolvo.infrastructure.persistencia.SesionesRefreshJpa;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Dos peticiones de refresco con el mismo bono a la vez: solo una puede rotarlo. */
@Tag("full")
@SpringBootTest(classes = ResolvoApplication.class)
@Import(ConcurrenciaRefreshTest.Sesiones.class)
class ConcurrenciaRefreshTest {

  /**
   * Espera a la otra peticion justo despues de leer el bono, para que las dos lecturas se solapen. Si
   * la lectura bloquea la fila, la segunda no llega a la barrera y la primera sigue al agotar la espera.
   */
  static class SesionesConBarrera implements SesionesRefresh {
    private final SesionesRefresh real;
    private volatile CyclicBarrier barrera;

    SesionesConBarrera(SesionesRefresh real) {
      this.real = real;
    }

    void armar() {
      barrera = new CyclicBarrier(2);
    }

    private <T> T trasEsperar(T leido) {
      CyclicBarrier actual = barrera;
      if (actual != null) {
        try {
          actual.await(1, TimeUnit.SECONDS);
        } catch (InterruptedException interrumpido) {
          Thread.currentThread().interrupt();
        } catch (Exception sinPareja) {
          // La otra peticion espera al cerrojo de la fila: seguimos solos.
        }
      }
      return leido;
    }

    @Override
    public void guardar(BonoRefresh bono) {
      real.guardar(bono);
    }

    @Override
    public Optional<BonoRefresh> porToken(String token) {
      return trasEsperar(real.porToken(token));
    }

    @Override
    public void revocarFamilia(UUID familia) {
      real.revocarFamilia(familia);
    }

    @Override
    public String tokenNuevo() {
      return real.tokenNuevo();
    }
  }

  @TestConfiguration
  static class Sesiones {
    @Bean
    @Primary
    SesionesConBarrera sesionesConBarrera(SesionesRefreshJpa real) {
      return new SesionesConBarrera(real);
    }
  }

  @DynamicPropertySource
  static void postgres(DynamicPropertyRegistry registro) {
    PostgresDePrueba.registrar(registro);
  }

  @Autowired AplicacionDeResolvo resolvo;
  @Autowired SesionesConBarrera sesiones;

  @Test
  void dosRefrescosALaVezSoloEmitenUnaSesion() throws Exception {
    SesionIniciada inicial = resolvo.entrar("cliente@acme.test", "demo-resolvo");
    sesiones.armar();

    ExecutorService hilos = Executors.newFixedThreadPool(2);
    List<Future<SesionIniciada>> trabajos = new ArrayList<>();
    CountDownLatch salida = new CountDownLatch(1);
    try {
      for (int i = 0; i < 2; i++) {
        trabajos.add(
            hilos.submit(
                () -> {
                  salida.await();
                  return resolvo.refrescar(inicial.refresh());
                }));
      }
      salida.countDown();

      int sesionesEmitidas = 0;
      int rechazos = 0;
      for (Future<SesionIniciada> trabajo : trabajos) {
        try {
          trabajo.get(10, TimeUnit.SECONDS);
          sesionesEmitidas++;
        } catch (ExecutionException fallo) {
          assertThat(fallo.getCause()).isInstanceOf(CredencialesInvalidas.class);
          rechazos++;
        }
      }

      assertThat(sesionesEmitidas).isEqualTo(1);
      assertThat(rechazos).isEqualTo(1);
    } finally {
      hilos.shutdownNow();
    }
  }
}

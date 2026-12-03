package com.admaal.resolvo.infrastructure.seguridad;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

/**
 * La cookie de refresh sale con Secure salvo que se diga lo contrario: si a un despliegue le falta
 * la variable, no la manda en claro. En local no estorba, porque el navegador trata localhost como
 * contexto seguro.
 */
class CookieSecurePorDefectoTest {

  /** Solo application.yml: sin variables de entorno ni propiedades del sistema de la maquina. */
  private static StandardEnvironment soloApplicationYml() {
    StandardEnvironment entorno = new StandardEnvironment();
    entorno.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
    entorno.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
    try {
      List<PropertySource<?>> fuentes =
          new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"));
      fuentes.forEach(fuente -> entorno.getPropertySources().addLast(fuente));
    } catch (IOException error) {
      throw new UncheckedIOException(error);
    }
    return entorno;
  }

  @Test
  void laCookieDeRefreshEsSecurePorDefecto() {
    Boolean secure = soloApplicationYml().getProperty("resolvo.cookie.secure", Boolean.class);

    assertThat(secure).isTrue();
  }

  @Test
  void unaVariableDeEntornoPuedeApagarla() {
    StandardEnvironment entorno = soloApplicationYml();
    entorno
        .getPropertySources()
        .addFirst(
            new org.springframework.core.env.MapPropertySource(
                "entorno", java.util.Map.of("RESOLVO_COOKIE_SECURE", "false")));

    assertThat(entorno.getProperty("resolvo.cookie.secure", Boolean.class)).isFalse();
  }
}

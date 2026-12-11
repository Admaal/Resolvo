package com.admaal.resolvo.infrastructure.seguridad;

import static org.assertj.core.api.Assertions.assertThat;

import com.admaal.resolvo.application.VerificadorContrasena;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

class VerificadorContrasenaTest {

  /** Anota los hashes con que se compara para ver que un email inexistente tambien paga bcrypt. */
  static class EncoderQueAnota implements PasswordEncoder {
    final List<String> comparados = new ArrayList<>();
    private final PasswordEncoder bcrypt = new BCryptPasswordEncoder();

    @Override
    public String encode(CharSequence plana) {
      return bcrypt.encode(plana);
    }

    @Override
    public boolean matches(CharSequence plana, String hash) {
      comparados.add(hash);
      return bcrypt.matches(plana, hash);
    }
  }

  @Test
  void sinHashComparaContraUnBcryptDeRellenoYNoCoincide() {
    EncoderQueAnota encoder = new EncoderQueAnota();
    VerificadorContrasena verificador = SeguridadConfig.verificadorCon(encoder);

    assertThat(verificador.coincide("demo-resolvo", null)).isFalse();
    assertThat(encoder.comparados).hasSize(1);
    assertThat(encoder.comparados.get(0)).startsWith("$2a$10$");
  }

  @Test
  void conHashCompruebaLaContrasenaReal() {
    BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    VerificadorContrasena verificador = SeguridadConfig.verificadorCon(encoder);
    String hash = encoder.encode("demo-resolvo");

    assertThat(verificador.coincide("demo-resolvo", hash)).isTrue();
    assertThat(verificador.coincide("mala", hash)).isFalse();
  }
}

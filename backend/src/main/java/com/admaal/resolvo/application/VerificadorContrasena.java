package com.admaal.resolvo.application;

public interface VerificadorContrasena {
  /**
   * Con {@code hash} nulo (no hay usuario con ese email) compara contra un hash de relleno y devuelve
   * false: tarda lo mismo que con un usuario real y el tiempo de respuesta no delata que email existe.
   */
  boolean coincide(String plana, String hash);
}

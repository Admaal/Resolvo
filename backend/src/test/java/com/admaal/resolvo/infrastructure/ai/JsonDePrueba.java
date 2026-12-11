package com.admaal.resolvo.infrastructure.ai;

import tools.jackson.databind.json.JsonMapper;

/** El mapper con los mismos valores que el de la aplicacion (spring.jackson.use-jackson2-defaults). */
final class JsonDePrueba {

  static final JsonMapper JSON = JsonMapper.builderWithJackson2Defaults().build();

  private JsonDePrueba() {}
}

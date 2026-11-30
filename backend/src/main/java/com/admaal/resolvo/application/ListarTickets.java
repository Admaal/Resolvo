package com.admaal.resolvo.application;

import com.admaal.resolvo.domain.Rol;
import com.admaal.resolvo.domain.Ticket;
import com.admaal.resolvo.domain.UsuarioId;

public final class ListarTickets {

  /** Pasada esta pagina el desplazamiento ya no cabe en un int; mas alla no hay nada que ver. */
  static final int PAGINA_MAXIMA = 1_000_000;

  private final TicketRepositorio tickets;

  public ListarTickets(TicketRepositorio tickets) {
    this.tickets = tickets;
  }

  public Pagina<Ticket> ejecutar(ConsultaTickets consulta) {
    int pedido = consulta.tamano();
    int tamano = pedido < 1 ? 20 : Math.min(pedido, 50);
    int pagina = Math.min(Math.max(0, consulta.pagina()), PAGINA_MAXIMA);
    // La misma regla que Ticket.visiblePara, pero en la consulta: un cliente solo pagina los suyos.
    UsuarioId soloDe = consulta.rol() == Rol.CLIENTE ? consulta.solicitanteId() : null;
    FiltroTickets filtro =
        new FiltroTickets(
            consulta.organizacionId(),
            soloDe,
            consulta.estado(),
            consulta.prioridad(),
            consulta.asignadoId());
    return tickets.pagina(filtro, pagina, tamano);
  }
}

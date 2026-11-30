package com.admaal.resolvo.application;

import com.admaal.resolvo.domain.OrganizacionId;
import com.admaal.resolvo.domain.Ticket;
import com.admaal.resolvo.domain.TicketId;
import java.util.List;
import java.util.Optional;

public interface TicketRepositorio {
  void guardar(Ticket ticket);

  Optional<Ticket> porId(OrganizacionId organizacionId, TicketId ticketId);

  /** El codigo ({@code RS-3}) es unico por organizacion: otra organizacion no lo ve. */
  Optional<Ticket> porCodigo(OrganizacionId organizacionId, String codigo);

  /** Todos los tickets de la organizacion con sus comentarios: para indexar, no para listar. */
  List<Ticket> deLaOrganizacion(OrganizacionId organizacionId);

  /**
   * Una pagina del listado, filtrada, contada y ordenada en la base: del mas reciente al mas antiguo.
   * Los tickets vienen sin comentarios; solo sirven para listar.
   */
  Pagina<Ticket> pagina(FiltroTickets filtro, int pagina, int tamano);
}

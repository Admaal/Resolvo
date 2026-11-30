package com.admaal.resolvo.infrastructure.persistencia;

import com.admaal.resolvo.application.FiltroTickets;
import com.admaal.resolvo.application.Pagina;
import com.admaal.resolvo.application.TicketRepositorio;
import com.admaal.resolvo.domain.OrganizacionId;
import com.admaal.resolvo.domain.Ticket;
import com.admaal.resolvo.domain.TicketId;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Repository;

@Repository
public class TicketRepositorioJpa implements TicketRepositorio {

  private final TicketJpa tickets;

  public TicketRepositorioJpa(TicketJpa tickets) {
    this.tickets = tickets;
  }

  @Override
  public void guardar(Ticket ticket) {
    TicketEntity fila = tickets.findById(ticket.id().valor()).orElseGet(TicketEntity::new);
    Mapeo.copiar(ticket, fila);
    tickets.save(fila);
  }

  @Override
  public Optional<Ticket> porId(OrganizacionId organizacionId, TicketId ticketId) {
    return tickets
        .porIdEnOrganizacion(organizacionId.valor(), ticketId.valor())
        .map(Mapeo::ticket);
  }

  @Override
  public Optional<Ticket> porCodigo(OrganizacionId organizacionId, String codigo) {
    return tickets.porCodigoEnOrganizacion(organizacionId.valor(), codigo).map(Mapeo::ticket);
  }

  @Override
  public List<Ticket> deLaOrganizacion(OrganizacionId organizacionId) {
    return tickets.deLaOrganizacion(organizacionId.valor()).stream().map(Mapeo::ticket).toList();
  }

  @Override
  public Pagina<Ticket> pagina(FiltroTickets filtro, int pagina, int tamano) {
    Specification<TicketEntity> donde =
        igual("organizacionId", filtro.organizacionId().valor())
            .and(igual("autorId", filtro.autorId() == null ? null : filtro.autorId().valor()))
            .and(igual("estado", filtro.estado()))
            .and(igual("prioridad", filtro.prioridad()))
            .and(igual("asignadoId", filtro.asignadoId() == null ? null : filtro.asignadoId().valor()));
    Page<TicketEntity> filas =
        tickets.findAll(
            donde,
            PageRequest.of(
                pagina, tamano, Sort.by(Sort.Order.desc("abiertoEn"), Sort.Order.asc("id"))));
    return new Pagina<>(
        filas.stream().map(Mapeo::ticketSinComentarios).toList(),
        pagina,
        tamano,
        filas.getTotalElements());
  }

  /** Sin valor no filtra. */
  private static Specification<TicketEntity> igual(String campo, Object valor) {
    return (raiz, consulta, criterio) ->
        valor == null ? criterio.conjunction() : criterio.equal(raiz.get(campo), valor);
  }
}

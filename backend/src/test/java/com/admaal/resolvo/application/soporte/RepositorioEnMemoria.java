package com.admaal.resolvo.application.soporte;

import com.admaal.resolvo.application.FiltroTickets;
import com.admaal.resolvo.application.Pagina;
import com.admaal.resolvo.application.TicketRepositorio;
import com.admaal.resolvo.domain.OrganizacionId;
import com.admaal.resolvo.domain.Ticket;
import com.admaal.resolvo.domain.TicketId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

public final class RepositorioEnMemoria implements TicketRepositorio {

  private final ArrayList<Ticket> guardados = new ArrayList<>();
  private int vecesGuardado;

  @Override
  public void guardar(Ticket ticket) {
    vecesGuardado++;
    guardados.removeIf(existente -> existente.id().equals(ticket.id()));
    guardados.add(ticket);
  }

  @Override
  public Optional<Ticket> porId(OrganizacionId organizacionId, TicketId ticketId) {
    return guardados.stream()
        .filter(ticket -> ticket.id().equals(ticketId) && ticket.organizacionId().equals(organizacionId))
        .findFirst();
  }

  @Override
  public Optional<Ticket> porCodigo(OrganizacionId organizacionId, String codigo) {
    return guardados.stream()
        .filter(ticket -> ticket.codigo().equals(codigo) && ticket.organizacionId().equals(organizacionId))
        .findFirst();
  }

  @Override
  public List<Ticket> deLaOrganizacion(OrganizacionId organizacionId) {
    return guardados.stream().filter(ticket -> ticket.organizacionId().equals(organizacionId)).toList();
  }

  @Override
  public Pagina<Ticket> pagina(FiltroTickets filtro, int pagina, int tamano) {
    List<Ticket> filtrados =
        guardados.stream()
            .filter(ticket -> ticket.organizacionId().equals(filtro.organizacionId()))
            .filter(ticket -> filtro.autorId() == null || ticket.autorId().equals(filtro.autorId()))
            .filter(ticket -> ticket.coincide(filtro.estado(), filtro.prioridad(), filtro.asignadoId()))
            .sorted(Comparator.comparing(Ticket::abiertoEn).reversed())
            .toList();
    long desde = (long) pagina * tamano;
    List<Ticket> ventana =
        filtrados.stream().skip(Math.min(desde, filtrados.size())).limit(tamano).toList();
    return new Pagina<>(ventana, pagina, tamano, filtrados.size());
  }

  public int vecesGuardado() {
    return vecesGuardado;
  }
}

package com.admaal.resolvo.application;

import com.admaal.resolvo.domain.EstadoTicket;
import com.admaal.resolvo.domain.OrganizacionId;
import com.admaal.resolvo.domain.Prioridad;
import com.admaal.resolvo.domain.UsuarioId;

/**
 * Filtro del listado. {@code autorId} no nulo deja solo los tickets de esa persona (un cliente solo
 * ve los suyos); los demas campos nulos no filtran.
 */
public record FiltroTickets(
    OrganizacionId organizacionId,
    UsuarioId autorId,
    EstadoTicket estado,
    Prioridad prioridad,
    UsuarioId asignadoId) {}

package com.tenisreserve.reservas;

import java.net.URI;

import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Convierte las reglas de reserva incumplidas en un problema RFC 9457 con un código estable y un
 * mensaje claro. Solo para los controllers de este paquete.
 */
@RestControllerAdvice(basePackageClasses = ErroresDeReservaHandler.class)
class ErroresDeReservaHandler {

    @ExceptionHandler(ErrorDeReserva.class)
    ResponseEntity<ProblemDetail> regla(ErrorDeReserva e) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(e.estado(), e.getMessage());
        problema.setType(URI.create("https://tenisreserve.app/errores/" + e.codigo().toLowerCase().replace('_', '-')));
        problema.setTitle(e.codigo());
        problema.setProperty("code", e.codigo());
        return ResponseEntity.status(e.estado()).body(problema);
    }
}

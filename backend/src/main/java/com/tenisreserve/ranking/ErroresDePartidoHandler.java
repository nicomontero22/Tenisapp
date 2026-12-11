package com.tenisreserve.ranking;

import java.net.URI;

import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Convierte las reglas de partidos incumplidas en un problema RFC 9457 con código estable. */
@RestControllerAdvice(basePackageClasses = ErroresDePartidoHandler.class)
class ErroresDePartidoHandler {

    @ExceptionHandler(ErrorDePartido.class)
    ResponseEntity<ProblemDetail> regla(ErrorDePartido e) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(e.estado(), e.getMessage());
        problema.setType(URI.create("https://tenisreserve.app/errores/" + e.codigo().toLowerCase().replace('_', '-')));
        problema.setTitle(e.codigo());
        problema.setProperty("code", e.codigo());
        return ResponseEntity.status(e.estado()).body(problema);
    }
}

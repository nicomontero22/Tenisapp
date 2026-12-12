package com.tenisreserve.club;

import java.net.URI;

import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Problema RFC 9457 con código estable para los controllers del panel y del pase de ingreso. */
@RestControllerAdvice(basePackageClasses = ErroresDeClubHandler.class)
class ErroresDeClubHandler {

    @ExceptionHandler(ErrorDeClub.class)
    ResponseEntity<ProblemDetail> regla(ErrorDeClub e) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(e.estado(), e.getMessage());
        problema.setType(URI.create("https://tenisreserve.app/errores/" + e.codigo().toLowerCase().replace('_', '-')));
        problema.setTitle(e.codigo());
        problema.setProperty("code", e.codigo());
        return ResponseEntity.status(e.estado()).body(problema);
    }
}

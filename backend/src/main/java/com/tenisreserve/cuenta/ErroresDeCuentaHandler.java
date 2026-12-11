package com.tenisreserve.cuenta;

import java.net.URI;

import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Convierte las reglas de la cuenta en un problema RFC 9457 con código estable. Solo para este paquete. */
@RestControllerAdvice(basePackageClasses = ErroresDeCuentaHandler.class)
class ErroresDeCuentaHandler {

    @ExceptionHandler(ErrorDeCuenta.class)
    ResponseEntity<ProblemDetail> regla(ErrorDeCuenta e) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(e.estado(), e.getMessage());
        problema.setType(URI.create("https://tenisreserve.app/errores/" + e.codigo().toLowerCase().replace('_', '-')));
        problema.setTitle(e.codigo());
        problema.setProperty("code", e.codigo());
        return ResponseEntity.status(e.estado()).body(problema);
    }
}

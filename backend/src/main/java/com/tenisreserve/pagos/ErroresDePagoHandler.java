package com.tenisreserve.pagos;

import java.net.URI;

import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Igual que en reservas: problema RFC 9457 con "code" estable y "detail" en español. */
@RestControllerAdvice(basePackageClasses = ErroresDePagoHandler.class)
class ErroresDePagoHandler {

    @ExceptionHandler(ErrorDePago.class)
    ResponseEntity<ProblemDetail> regla(ErrorDePago e) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(e.estado(), e.getMessage());
        problema.setType(URI.create("https://tenisreserve.app/errores/" + e.codigo().toLowerCase().replace('_', '-')));
        problema.setTitle(e.codigo());
        problema.setProperty("code", e.codigo());
        return ResponseEntity.status(e.estado()).body(problema);
    }
}

package com.tenisreserve.pagos;

import org.springframework.http.HttpStatus;

/** Una regla de pago que no se cumple: código estable para el front y mensaje claro para el jugador. */
public class ErrorDePago extends RuntimeException {

    private final HttpStatus estado;
    private final String codigo;

    public ErrorDePago(HttpStatus estado, String codigo, String mensaje) {
        super(mensaje);
        this.estado = estado;
        this.codigo = codigo;
    }

    public HttpStatus estado() {
        return estado;
    }

    public String codigo() {
        return codigo;
    }

    static ErrorDePago noEncontrada() {
        return new ErrorDePago(HttpStatus.NOT_FOUND, "NO_ENCONTRADA", "No encontramos esa reserva.");
    }

    static ErrorDePago conflicto(String codigo, String mensaje) {
        return new ErrorDePago(HttpStatus.CONFLICT, codigo, mensaje);
    }
}

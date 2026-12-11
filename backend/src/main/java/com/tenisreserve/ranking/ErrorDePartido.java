package com.tenisreserve.ranking;

import org.springframework.http.HttpStatus;

/** Una regla de resultados o ranking que no se cumple: código estable y mensaje para el jugador. */
public class ErrorDePartido extends RuntimeException {

    private final HttpStatus estado;
    private final String codigo;

    public ErrorDePartido(HttpStatus estado, String codigo, String mensaje) {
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

    /** 404 también cuando existe pero no es tuyo: no se revela que existe. */
    static ErrorDePartido reservaNoEncontrada() {
        return new ErrorDePartido(HttpStatus.NOT_FOUND, "NO_ENCONTRADA", "No encontramos esa reserva.");
    }

    static ErrorDePartido partidoNoEncontrado() {
        return new ErrorDePartido(HttpStatus.NOT_FOUND, "PARTIDO_NO_ENCONTRADO", "No encontramos ese partido.");
    }
}

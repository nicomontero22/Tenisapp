package com.tenisreserve.club;

import org.springframework.http.HttpStatus;

/** Una regla del panel del club o del check-in que no se cumple: código estable y mensaje en español. */
public class ErrorDeClub extends RuntimeException {

    private final HttpStatus estado;
    private final String codigo;

    public ErrorDeClub(HttpStatus estado, String codigo, String mensaje) {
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

    /** 404 también cuando existe pero es de otro club: no se revela que existe. */
    static ErrorDeClub noEncontrado(String que) {
        return new ErrorDeClub(HttpStatus.NOT_FOUND, "NO_ENCONTRADO", "No encontramos " + que + ".");
    }
}

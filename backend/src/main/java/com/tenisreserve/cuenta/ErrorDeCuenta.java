package com.tenisreserve.cuenta;

import org.springframework.http.HttpStatus;

/** Una regla de la cuenta que no se cumple, con un código estable para el front y un mensaje en español. */
public class ErrorDeCuenta extends RuntimeException {

    private final HttpStatus estado;
    private final String codigo;

    public ErrorDeCuenta(HttpStatus estado, String codigo, String mensaje) {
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
}

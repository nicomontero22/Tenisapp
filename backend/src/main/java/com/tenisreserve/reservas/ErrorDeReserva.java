package com.tenisreserve.reservas;

import org.springframework.http.HttpStatus;

/**
 * Una regla de reserva o de lista de espera que no se cumple. Lleva un código estable (para que el
 * front elija qué mostrar) y un mensaje en español pensado para el jugador.
 */
public class ErrorDeReserva extends RuntimeException {

    private final HttpStatus estado;
    private final String codigo;

    public ErrorDeReserva(HttpStatus estado, String codigo, String mensaje) {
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

    static ErrorDeReserva noEncontrada() {
        // 404 también cuando existe pero es de otro: no se revela que existe.
        return new ErrorDeReserva(HttpStatus.NOT_FOUND, "NO_ENCONTRADA", "No encontramos esa reserva.");
    }

    static ErrorDeReserva turnoTomado() {
        return new ErrorDeReserva(HttpStatus.CONFLICT, "TURNO_TOMADO",
                "Ese turno lo acaba de tomar otra persona. Podés anotarte en la lista de espera.");
    }
}

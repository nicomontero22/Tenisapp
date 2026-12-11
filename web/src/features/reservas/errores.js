/** Error de regla con código estable (TURNO_TOMADO, MAXIMO_DE_HOLDS...) y un mensaje para mostrar. */
export class ErrorDeReserva extends Error {
  constructor(codigo, mensaje, estado) {
    super(mensaje);
    this.codigo = codigo;
    this.estado = estado;
  }
}

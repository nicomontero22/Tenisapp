// Por qué se devuelve un pago (payments.refund_reason), dicho para el jugador.
export const MOTIVOS = {
  CANCELACION_EN_PLAZO: 'Cancelaste a tiempo: te devolvemos lo que pagaste.',
  CANCELACION_DEL_HOLD: 'Soltaste el turno: te devolvemos lo que pagaste.',
  CANCELADA_POR_EL_CLUB: 'El club canceló el turno: te devolvemos todo.',
  CANCELO_QUIEN_RESERVO: 'Quien reservó canceló el turno: te devolvemos tu parte.',
  FALTO_EL_OTRO_PAGO: 'No llegó el otro pago a tiempo: te devolvemos tu parte.',
  TURNO_YA_TOMADO: 'Tu pago llegó cuando el turno ya era de otra persona: te lo devolvemos.',
  MONTO_DISTINTO: 'Ese pago no coincidía con el monto del turno: te lo devolvemos.',
  LINK_VIEJO: 'Pagaste un link que ya no servía: te lo devolvemos.',
  PAGO_DUPLICADO: 'Esa parte ya estaba paga: te devolvemos el pago repetido.',
  RESERVA_NO_ACTIVA: 'La reserva ya no estaba activa: te devolvemos el pago.',
  REINTEGRO_EN_MERCADO_PAGO: 'El pago se devolvió desde Mercado Pago.',
};

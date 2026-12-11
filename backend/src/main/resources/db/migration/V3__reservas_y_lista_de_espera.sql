-- Fase 3: reservas con HOLD, cancelación, lista de espera y puntaje de asistencia.

-- Cancelación: cuándo se canceló y si fue tarde (fuera del plazo de la política del club).
ALTER TABLE bookings
    ADD COLUMN cancelled_at      timestamptz,
    ADD COLUMN late_cancellation boolean NOT NULL DEFAULT false;

-- Lista de espera: el fin del turno pedido y el HOLD que se le ofreció al primero de la fila.
ALTER TABLE waitlist_entries
    ADD COLUMN end_at             timestamptz,
    ADD COLUMN offered_booking_id uuid REFERENCES bookings (id),
    ADD COLUMN updated_at         timestamptz NOT NULL DEFAULT now(),
    ADD CONSTRAINT waitlist_end_after_start CHECK (end_at IS NULL OR end_at > start_at),
    ADD CONSTRAINT waitlist_offer_has_deadline CHECK (status <> 'OFFERED' OR (offered_until IS NOT NULL AND offered_booking_id IS NOT NULL));

-- La fila de un turno, en orden.
CREATE INDEX waitlist_slot_idx ON waitlist_entries (court_id, start_at, position)
    WHERE status IN ('WAITING', 'OFFERED');
-- Para contar cuántos turnos espera cada usuario (máximo 3).
CREATE INDEX waitlist_user_active_idx ON waitlist_entries (user_id)
    WHERE status IN ('WAITING', 'OFFERED');
-- Una sola oferta viva por turno: la oferta es solo para el primero de la fila.
CREATE UNIQUE INDEX waitlist_one_offer_per_slot_uq ON waitlist_entries (court_id, start_at)
    WHERE status = 'OFFERED';
-- Ofertas vencidas que busca la tarea programada.
CREATE INDEX waitlist_offer_expiry_idx ON waitlist_entries (offered_until) WHERE status = 'OFFERED';

-- Historial del puntaje de asistencia. Solo lo escribe el servidor.
-- Un mismo hecho (check-in, falta, cancelación tardía) cuenta una sola vez por reserva.
CREATE TABLE attendance_events (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     uuid        NOT NULL REFERENCES users (id),
    booking_id  uuid        NOT NULL REFERENCES bookings (id),
    kind        varchar(20) NOT NULL CHECK (kind IN ('CHECK_IN', 'NO_SHOW', 'LATE_CANCELLATION')),
    delta       integer     NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),
    UNIQUE (booking_id, user_id, kind)
);
CREATE INDEX attendance_events_user_idx ON attendance_events (user_id, created_at);

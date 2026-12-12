-- Fase 6: panel del club, reservas manuales, auditoría e ingreso con QR.

-- Reserva manual: la carga el encargado para alguien que llamó por teléfono (paga en el club).
-- user_id queda con el admin que la cargó; el cliente va en customer_name / customer_phone.
ALTER TABLE bookings
    ADD COLUMN source         varchar(10)  NOT NULL DEFAULT 'APP' CHECK (source IN ('APP', 'MANUAL')),
    ADD COLUMN customer_name  varchar(120),
    ADD COLUMN customer_phone varchar(32),
    -- Cuándo se cerró el turno (se marcaron las faltas de quien no hizo check-in).
    ADD COLUMN closed_at      timestamptz,
    ADD CONSTRAINT bookings_manual_con_cliente CHECK (source = 'APP' OR customer_name IS NOT NULL);
CREATE INDEX bookings_por_cerrar_idx ON bookings (end_at) WHERE status = 'CONFIRMED' AND closed_at IS NULL;

-- Desde cuándo el club usa el check-in. Sin fecha no se marcan faltas: un club que no escanea no
-- debe bajarle el puntaje a nadie.
ALTER TABLE clubs ADD COLUMN checkin_enabled_at timestamptz;

-- Registro de auditoría del panel: precios, bloqueos, reservas manuales y ajustes del club.
CREATE TABLE admin_audit_log (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    club_id     uuid        NOT NULL REFERENCES clubs (id) ON DELETE CASCADE,
    actor_id    uuid        NOT NULL REFERENCES users (id),
    action      varchar(40) NOT NULL,
    entity_id   uuid,
    details     jsonb       NOT NULL DEFAULT '{}'::jsonb,
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX admin_audit_log_club_idx ON admin_audit_log (club_id, created_at DESC);

-- Pase de ingreso de un jugador a una reserva: el QR lleva solo el token (al azar, sin datos
-- personales) y el código corto sirve para cargarlo a mano. Sirve una sola vez (used_at).
-- Del token se guarda solo su SHA-256 en hex: quien lea la base no puede armar un QR válido.
CREATE TABLE checkin_passes (
    booking_id  uuid        NOT NULL REFERENCES bookings (id) ON DELETE CASCADE,
    user_id     uuid        NOT NULL REFERENCES users (id),
    token_hash  char(64)    NOT NULL UNIQUE,
    short_code  varchar(8)  NOT NULL UNIQUE,
    created_at  timestamptz NOT NULL DEFAULT now(),
    used_at     timestamptz,
    PRIMARY KEY (booking_id, user_id)
);

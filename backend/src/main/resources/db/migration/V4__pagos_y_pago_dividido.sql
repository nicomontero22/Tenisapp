-- Fase 4: pagos con Mercado Pago (Checkout Pro), reintegros y "Pagá tu mitad".

-- Pagar todo o dividir: cada reserva tiene una o dos partes. La suma de las partes es lo que se
-- cobra online (el precio, o la seña si el club cobra seña); lo calcula el servidor. La parte 2 de un pago dividido no tiene dueño hasta que
-- el rival se suma con el link de invitación.
CREATE TABLE payment_shares (
    id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id      uuid          NOT NULL REFERENCES bookings (id) ON DELETE CASCADE,
    position        smallint      NOT NULL CHECK (position IN (1, 2)),
    holder_user_id  uuid          REFERENCES users (id),
    amount          numeric(12,2) NOT NULL CHECK (amount > 0),
    status          varchar(20)   NOT NULL DEFAULT 'PENDING'
                    CHECK (status IN ('PENDING', 'PAID', 'REFUND_PENDING', 'REFUNDED')),
    paid_by         uuid          REFERENCES users (id),
    paid_at         timestamptz,
    created_at      timestamptz   NOT NULL DEFAULT now(),
    updated_at      timestamptz   NOT NULL DEFAULT now(),
    UNIQUE (booking_id, position),
    UNIQUE (booking_id, holder_user_id),
    CHECK (position = 2 OR holder_user_id IS NOT NULL),
    CHECK (status = 'PENDING' OR paid_by IS NOT NULL)
);

-- Cada link de Checkout Pro: atado a una parte, a quien paga y a su monto. Su id viaja como
-- external_reference y es lo que el webhook usa para saber qué se pagó.
CREATE TABLE payment_intents (
    id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id      uuid          NOT NULL REFERENCES bookings (id) ON DELETE CASCADE,
    share_id        uuid          NOT NULL REFERENCES payment_shares (id) ON DELETE CASCADE,
    payer_user_id   uuid          NOT NULL REFERENCES users (id),
    amount          numeric(12,2) NOT NULL CHECK (amount > 0),
    currency        char(3)       NOT NULL DEFAULT 'ARS',
    preference_id   varchar(128)  NOT NULL,
    checkout_url    varchar(1024) NOT NULL,
    -- SUPERSEDED: la parte cambió de monto (por ejemplo, se dividió) y este link ya no sirve.
    status          varchar(20)   NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'SUPERSEDED')),
    expires_at      timestamptz,
    created_at      timestamptz   NOT NULL DEFAULT now()
);
CREATE INDEX payment_intents_share_idx ON payment_intents (share_id, payer_user_id) WHERE status = 'OPEN';

-- Pagos: el estado REFUND_PENDING es la cola de reintegros (una tarea los manda a Mercado Pago).
ALTER TABLE payments DROP CONSTRAINT payments_status_check;
ALTER TABLE payments
    ADD CONSTRAINT payments_status_check
        CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'REFUND_PENDING', 'REFUNDED', 'CANCELLED')),
    ADD COLUMN intent_id           uuid REFERENCES payment_intents (id),
    ADD COLUMN share_id            uuid REFERENCES payment_shares (id),
    ADD COLUMN refund_requested_at timestamptz,
    ADD COLUMN refund_reason       varchar(40),
    ADD COLUMN mp_refund_id        varchar(64),
    ADD COLUMN refund_attempts     integer     NOT NULL DEFAULT 0,
    -- Si Mercado Pago falla, se reintenta más espaciado pero nunca se abandona: la plata se debe.
    ADD COLUMN refund_next_attempt_at timestamptz,
    ADD COLUMN updated_at          timestamptz NOT NULL DEFAULT now(),
    -- Todo reintegro queda registrado con cuándo y por qué (refund_requested_by vacío = lo pidió el sistema).
    ADD CONSTRAINT payments_refund_registrado
        CHECK (status NOT IN ('REFUND_PENDING', 'REFUNDED') OR (refund_requested_at IS NOT NULL AND refund_reason IS NOT NULL));
CREATE INDEX payments_refund_queue_idx ON payments (refund_next_attempt_at, refund_requested_at) WHERE status = 'REFUND_PENDING';

-- Seña: cada club define qué porcentaje del turno se paga online (100 = el turno completo).
-- El resto se paga en el club. La seña no se reintegra si el jugador cancela.
ALTER TABLE clubs
    ADD COLUMN deposit_percent smallint NOT NULL DEFAULT 100 CHECK (deposit_percent BETWEEN 1 AND 100),
    -- Si el club exime de la seña a quien tiene puntaje de asistencia alto (reserva sin pagar online).
    ADD COLUMN waive_deposit_high_score boolean NOT NULL DEFAULT false;

-- Invitación al rival para "Pagá tu mitad". Código aleatorio, se usa una sola vez.
-- online_amount: lo que se cobra por Mercado Pago (se fija al armar el primer pago); deposit: si es una seña;
-- deposit_waived: el club lo eximió de la seña por puntaje alto (online_amount = 0, todo se paga en el club).
ALTER TABLE bookings
    ADD COLUMN split_invite_code varchar(64) UNIQUE,
    ADD COLUMN split_at          timestamptz,
    ADD COLUMN online_amount     numeric(12,2) CHECK (online_amount IS NULL OR online_amount >= 0),
    ADD COLUMN deposit           boolean NOT NULL DEFAULT false,
    ADD COLUMN deposit_waived    boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT bookings_waived_sin_cobro CHECK (NOT deposit_waived OR online_amount = 0);

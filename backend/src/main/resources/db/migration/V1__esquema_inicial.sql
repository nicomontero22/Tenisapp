-- Esquema inicial de TenisReserve (Fase 0).
-- Todas las fechas en UTC (timestamptz). Ids UUID para que no se puedan recorrer.

CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE users (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    firebase_uid        varchar(128) NOT NULL UNIQUE,
    name                varchar(120) NOT NULL,
    email               varchar(254) NOT NULL,
    phone               varchar(32),
    phone_verified      boolean      NOT NULL DEFAULT false,
    role                varchar(20)  NOT NULL DEFAULT 'PLAYER'
                        CHECK (role IN ('PLAYER', 'CLUB_ADMIN')),
    skill_level         varchar(20),
    elo                 integer      NOT NULL DEFAULT 1200,
    attendance_score    integer      NOT NULL DEFAULT 100
                        CHECK (attendance_score BETWEEN 0 AND 100),
    created_at          timestamptz  NOT NULL DEFAULT now(),
    updated_at          timestamptz  NOT NULL DEFAULT now(),
    deleted_at          timestamptz
);
-- Un email por cuenta, sin importar mayúsculas.
CREATE UNIQUE INDEX users_email_lower_uq ON users (lower(email));

CREATE TABLE clubs (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    name                varchar(120) NOT NULL,
    address             varchar(255),
    phone               varchar(32),
    timezone            varchar(64)  NOT NULL DEFAULT 'America/Argentina/Buenos_Aires',
    opening_hours       jsonb,
    cancellation_policy jsonb,
    created_at          timestamptz  NOT NULL DEFAULT now(),
    updated_at          timestamptz  NOT NULL DEFAULT now()
);

-- Qué usuarios administran qué club (un admin solo toca su club).
CREATE TABLE club_admins (
    club_id             uuid NOT NULL REFERENCES clubs (id) ON DELETE CASCADE,
    user_id             uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    PRIMARY KEY (club_id, user_id)
);

CREATE TABLE courts (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    club_id             uuid         NOT NULL REFERENCES clubs (id) ON DELETE CASCADE,
    name                varchar(80)  NOT NULL,
    surface             varchar(20)  NOT NULL
                        CHECK (surface IN ('CLAY', 'HARD', 'GRASS', 'SYNTHETIC', 'CARPET')),
    covered             boolean      NOT NULL DEFAULT false,
    has_lights          boolean      NOT NULL DEFAULT false,
    active              boolean      NOT NULL DEFAULT true,
    created_at          timestamptz  NOT NULL DEFAULT now(),
    UNIQUE (club_id, name)
);

CREATE TABLE price_rules (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    court_id            uuid          NOT NULL REFERENCES courts (id) ON DELETE CASCADE,
    day_of_week         smallint      NOT NULL CHECK (day_of_week BETWEEN 1 AND 7), -- ISO: 1 = lunes
    start_time          time          NOT NULL,
    end_time            time          NOT NULL,
    duration_minutes    integer       NOT NULL CHECK (duration_minutes IN (60, 90, 120, 150)),
    price               numeric(12,2) NOT NULL CHECK (price >= 0),
    CHECK (end_time > start_time)
);

CREATE TABLE court_blocks (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    court_id            uuid         NOT NULL REFERENCES courts (id) ON DELETE CASCADE,
    starts_at           timestamptz  NOT NULL,
    ends_at             timestamptz  NOT NULL,
    reason              varchar(20)  NOT NULL
                        CHECK (reason IN ('MAINTENANCE', 'CLASS', 'TOURNAMENT', 'PRIVATE_EVENT')),
    note                varchar(255),
    created_by          uuid REFERENCES users (id),
    created_at          timestamptz  NOT NULL DEFAULT now(),
    CHECK (ends_at > starts_at)
);

CREATE TABLE bookings (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    court_id            uuid          NOT NULL REFERENCES courts (id),
    user_id             uuid          NOT NULL REFERENCES users (id),
    start_at            timestamptz   NOT NULL,
    end_at              timestamptz   NOT NULL,
    status              varchar(20)   NOT NULL
                        CHECK (status IN ('HOLD', 'CONFIRMED', 'CANCELLED', 'EXPIRED')),
    hold_expires_at     timestamptz,
    price               numeric(12,2) NOT NULL CHECK (price >= 0),
    split               boolean       NOT NULL DEFAULT false,
    created_at          timestamptz   NOT NULL DEFAULT now(),
    updated_at          timestamptz   NOT NULL DEFAULT now(),
    CHECK (end_at > start_at),
    CHECK (status <> 'HOLD' OR hold_expires_at IS NOT NULL),
    -- Evita la doble reserva: dos reservas activas de la misma cancha no se pueden pisar.
    CONSTRAINT bookings_no_overlap EXCLUDE USING gist (
        court_id WITH =,
        tstzrange(start_at, end_at, '[)') WITH &&
    ) WHERE (status IN ('HOLD', 'CONFIRMED'))
);
CREATE INDEX bookings_user_idx ON bookings (user_id, start_at);
CREATE INDEX bookings_hold_expiry_idx ON bookings (hold_expires_at) WHERE status = 'HOLD';

CREATE TABLE booking_players (
    booking_id          uuid          NOT NULL REFERENCES bookings (id) ON DELETE CASCADE,
    user_id             uuid          NOT NULL REFERENCES users (id),
    share_amount        numeric(12,2) NOT NULL CHECK (share_amount >= 0),
    payment_status      varchar(20)   NOT NULL DEFAULT 'PENDING'
                        CHECK (payment_status IN ('PENDING', 'PAID', 'REFUNDED', 'FAILED')),
    checked_in          boolean       NOT NULL DEFAULT false,
    PRIMARY KEY (booking_id, user_id)
);

CREATE TABLE payments (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id          uuid          NOT NULL REFERENCES bookings (id),
    user_id             uuid          NOT NULL REFERENCES users (id),
    mp_payment_id       varchar(64)   UNIQUE, -- cada pago de Mercado Pago se procesa una sola vez
    status              varchar(20)   NOT NULL
                        CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'REFUNDED', 'CANCELLED')),
    amount              numeric(12,2) NOT NULL CHECK (amount >= 0),
    currency            char(3)       NOT NULL DEFAULT 'ARS',
    received_at         timestamptz,
    refunded_at         timestamptz,
    refund_requested_by uuid REFERENCES users (id),
    created_at          timestamptz   NOT NULL DEFAULT now()
);
CREATE INDEX payments_booking_idx ON payments (booking_id);

CREATE TABLE waitlist_entries (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    court_id            uuid         NOT NULL REFERENCES courts (id) ON DELETE CASCADE,
    start_at            timestamptz  NOT NULL,
    user_id             uuid         NOT NULL REFERENCES users (id),
    position            integer      NOT NULL CHECK (position > 0),
    status              varchar(20)  NOT NULL DEFAULT 'WAITING'
                        CHECK (status IN ('WAITING', 'OFFERED', 'ACCEPTED', 'EXPIRED', 'LEFT')),
    offered_until       timestamptz,
    created_at          timestamptz  NOT NULL DEFAULT now(),
    UNIQUE (court_id, start_at, user_id)
);

CREATE TABLE checkins (
    booking_id          uuid         NOT NULL REFERENCES bookings (id) ON DELETE CASCADE,
    user_id             uuid         NOT NULL REFERENCES users (id),
    checked_in_at       timestamptz  NOT NULL DEFAULT now(),
    method              varchar(10)  NOT NULL CHECK (method IN ('QR', 'CODE')),
    registered_by       uuid         NOT NULL REFERENCES users (id),
    PRIMARY KEY (booking_id, user_id)
);

CREATE TABLE matches (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    booking_id          uuid         NOT NULL UNIQUE REFERENCES bookings (id),
    player_a_id         uuid         NOT NULL REFERENCES users (id),
    player_b_id         uuid         NOT NULL REFERENCES users (id),
    winner_id           uuid         REFERENCES users (id),
    score               varchar(64),
    reported_by         uuid         NOT NULL REFERENCES users (id),
    confirmed_by_rival  boolean      NOT NULL DEFAULT false,
    confirmed_at        timestamptz,
    created_at          timestamptz  NOT NULL DEFAULT now(),
    CHECK (player_a_id <> player_b_id),
    CHECK (winner_id IS NULL OR winner_id IN (player_a_id, player_b_id))
);

CREATE TABLE rating_history (
    user_id             uuid         NOT NULL REFERENCES users (id),
    match_id            uuid         NOT NULL REFERENCES matches (id),
    elo_before          integer      NOT NULL,
    elo_after           integer      NOT NULL,
    created_at          timestamptz  NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, match_id)
);

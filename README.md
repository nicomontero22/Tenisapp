# TenisReserve

Reservas de canchas de tenis con pago por Mercado Pago, avisos, panel del club y ranking.

- `backend/`: API Spring Boot (fuente de verdad).
- `web/`: front React.
- `docs/plan.md`: plan por fases hasta la v1.
- `CLAUDE.md` y `.claude/agents/`: cómo trabajan los agentes (full stack, seguridad, pruebas).

## Levantarlo en tu compu

Necesitás Docker.

```bash
cp .env.example .env   # completá POSTGRES_PASSWORD, REDIS_PASSWORD (lo que quieras) y FIREBASE_PROJECT_ID
docker compose up --build
```

Sin `FIREBASE_PROJECT_ID` el backend no arranca a propósito: es el id del proyecto de Firebase de desarrollo (Configuración del proyecto > ID del proyecto) y sin él no puede validar los tokens de login.

- Front: http://localhost:3000
- API: http://localhost:8080/actuator/health

## Tests

```bash
cd backend && ./mvnw -B verify                    # usa Docker (Testcontainers)
cd web && CI=true npm test -- --watchAll=false
```

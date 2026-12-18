# Testes de Carga (k6) — Titureco Pro

Suíte de testes de carga com **k6** exercitando os 3 fluxos críticos contra a stack real (`API Gateway Go :8080` → `Spring Boot` → `PostgreSQL/PostGIS` + `Redis`).

## Pré-requisitos

- Stack local em execução: `docker compose up -d`
- [k6](https://k6.io/) instalado (`k6 version`)

## Cenários

| Script | Fluxo crítico | O que valida |
| :--- | :--- | :--- |
| `01-nearby-geo.js` | `GET /api/v1/attractions/nearby` | Latência `p95`/`p99` e taxa de erro da busca espacial PostGIS (20 VUs, 35s) |
| `02-booking-contention.js` | `POST /api/v1/reservations` + `Idempotency-Key` | 15 turistas simultâneos disputando 5 vagas: `0` oversell, `0` erros `5xx` e replay idempotente devolvendo o mesmo `id` |
| `03-gateway-ratelimit.js` | `POST /api/v1/reservations` (borda Go) | Burst de 30 reqs acima do limite `20/min`: respostas `429` com `Retry-After`, `X-RateLimit-Remaining: 0` e CORS |

## Como executar

### Cenários 1 e 2 (modo benchmark do Gateway)

Como o API Gateway aplica rate limit por IP (`r.RemoteAddr`, ignorando `X-Forwarded-For` por segurança), eleve temporariamente os limites para medir o upstream sem bloqueio de dev:

```bash
GATEWAY_RATE_LIMIT_REQUESTS=10000 BOOKING_RATE_LIMIT_REQUESTS=1000 docker compose up -d gateway
docker exec titureco_redis redis-cli -n 1 FLUSHDB

k6 run load-tests/01-nearby-geo.js
k6 run load-tests/02-booking-contention.js
```

### Cenário 3 (limites padrão do Gateway)

Restaure os limites padrão do Gateway, limpe o contador do Redis DB 1 e dispare o burst:

```bash
docker compose up -d gateway
docker exec titureco_redis redis-cli -n 1 FLUSHDB

k6 run load-tests/03-gateway-ratelimit.js
```

### Variáveis opcionais (`-e VAR=valor`)

| Variável | Script | Default |
| :--- | :--- | :--- |
| `BASE_URL` | todos | `http://localhost:8080` |
| `PEAK_VUS` | `01-nearby-geo.js` | `20` |
| `SLOT_CAPACITY` | `02-booking-contention.js` | `5` |
| `CONTENTION_VUS` | `02-booking-contention.js` | `15` |
| `GUIDE_EMAIL` / `GUIDE_PASSWORD` | `02-booking-contention.js` | `guia1@titureco.com` / `senha123` |
| `CORS_ORIGIN` | `03-gateway-ratelimit.js` | `http://localhost:5173` |

## Resultados medidos (local, Docker Compose)

| Cenário | Requisições | Throughput | Latência | Resultado |
| :--- | :---: | :---: | :---: | :--- |
| **01 — Busca PostGIS `/nearby`** | 5.098 | 145,29 req/s | `avg=6,45ms` · `p95=11,06ms` · `p99=16,00ms` | `0,00%` falhas · **10.196/10.196** checks |
| **02 — Disputa de vagas (`5` vagas vs `15` VUs)** | 55 (incl. setup/replay) | 12,36 req/s | `avg=161,9ms` · `p95=344,97ms` | **`5` x `201`**, **`10` x `409`**, **`0` x `5xx`**, **`5/5` idempotentes**, `remainingSpots=0` (**0 oversell**) |
| **03 — Rate limit no Gateway Go (`20/min`)** | 30 | 467,50 req/s | `avg=9,99ms` · `p95=34,75ms` | **`10` x `429`** com `Retry-After`, `X-RateLimit-Remaining: 0` e CORS · **`0` x `5xx`** · **50/50** checks |

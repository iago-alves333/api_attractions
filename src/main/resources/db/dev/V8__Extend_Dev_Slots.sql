-- Titureco Pro — Garante horários futuros abertos pelos próximos 30 dias para todas as atrações de desenvolvimento
-- Idempotente: utiliza ON CONFLICT (attraction_id, start_at) DO NOTHING

WITH attraction_configs(attraction_id, step_days, start_hour, duration_hours, capacity, price_override) AS (
    VALUES
        ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa'::uuid, 2,  9, 2, 12, NULL::numeric(10,2)), -- Centro Histórico (R$ 50,00)
        ('bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb'::uuid, 3,  8, 4,  8, 70.00::numeric(10,2)),-- Trilha da Cachoeira (promo R$ 70,00)
        ('cccccccc-cccc-cccc-cccc-cccccccccccc'::uuid, 2, 10, 3, 10, NULL::numeric(10,2)), -- Piscinas Naturais (R$ 120,00)
        ('f0000000-f000-f000-f000-f00000000000'::uuid, 2, 16, 2, 30, NULL::numeric(10,2)), -- Farol do Cabo Branco (Gratuito R$ 0,00)
        ('f1111111-f111-f111-f111-f11111111111'::uuid, 2, 17, 2, 25, NULL::numeric(10,2)), -- Pôr do Sol do Jacaré (R$ 25,00)
        ('f2222222-f222-f222-f222-f22222222222'::uuid, 3,  9, 3, 20, NULL::numeric(10,2)), -- Ilha de Areia Vermelha (R$ 45,00)
        ('f3333333-f333-f333-f333-f33333333333'::uuid, 3, 10, 2, 40, NULL::numeric(10,2)), -- Parque da Bica (R$ 2,00)
        ('f4444444-f444-f444-f444-f44444444444'::uuid, 4,  8, 8, 15, NULL::numeric(10,2))  -- Praias do Litoral Sul (R$ 150,00)
),
generated_slots AS (
    SELECT
        cfg.attraction_id,
        (date_trunc('day', NOW()) + make_interval(days => d.day_offset, hours => cfg.start_hour)) AS start_at,
        (date_trunc('day', NOW()) + make_interval(days => d.day_offset, hours => cfg.start_hour + cfg.duration_hours)) AS end_at,
        cfg.capacity,
        cfg.price_override
    FROM attraction_configs cfg
    CROSS JOIN LATERAL generate_series(1, 30, cfg.step_days) AS d(day_offset)
)
INSERT INTO public.attraction_slots (
    id, attraction_id, start_at, end_at, capacity, booked_spots, price_override, status, version, created_at
)
SELECT
    md5(gs.attraction_id::text || ':' || gs.start_at::text)::uuid,
    gs.attraction_id,
    gs.start_at,
    gs.end_at,
    gs.capacity,
    0,
    gs.price_override,
    'OPEN',
    0,
    NOW()
FROM generated_slots gs
WHERE EXISTS (SELECT 1 FROM public.attractions a WHERE a.id = gs.attraction_id)
ON CONFLICT (attraction_id, start_at) DO NOTHING;

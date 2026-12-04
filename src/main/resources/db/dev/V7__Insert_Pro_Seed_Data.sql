-- Titureco Pro — Dados fictícios completos para testes (usuários, atrações, reviews, horários, reservas, pagamentos e auditoria)
-- A senha para todas as contas de teste é: senha123
-- (Inclui ON CONFLICT DO NOTHING pois a migration V4 remove os registros legados da V2)

-- 0. Usuários, Atrações e Avaliações iniciais
INSERT INTO public.users (id, created_at, email, name, password, role) VALUES
('11111111-1111-1111-1111-111111111111', NOW(), 'admin@titureco.com', 'Administrador', '$2a$10$eyjovCRHtOZPdHyiLnseAepV5AcXLU1a6zVIcxzlouR8XUis7yyBq', 'ADMIN'),
('22222222-2222-2222-2222-222222222222', NOW(), 'guia1@titureco.com', 'João Guia', '$2a$10$eyjovCRHtOZPdHyiLnseAepV5AcXLU1a6zVIcxzlouR8XUis7yyBq', 'GUIDE'),
('33333333-3333-3333-3333-333333333333', NOW(), 'guia2@titureco.com', 'Maria Guia', '$2a$10$eyjovCRHtOZPdHyiLnseAepV5AcXLU1a6zVIcxzlouR8XUis7yyBq', 'GUIDE'),
('44444444-4444-4444-4444-444444444444', NOW(), 'turista1@titureco.com', 'Pedro Turista', '$2a$10$eyjovCRHtOZPdHyiLnseAepV5AcXLU1a6zVIcxzlouR8XUis7yyBq', 'TOURIST'),
('55555555-5555-5555-5555-555555555555', NOW(), 'turista2@titureco.com', 'Ana Turista', '$2a$10$eyjovCRHtOZPdHyiLnseAepV5AcXLU1a6zVIcxzlouR8XUis7yyBq', 'TOURIST')
ON CONFLICT (id) DO NOTHING;

INSERT INTO public.attractions (id, available_spots, description, location, price, title, version, guide_id, rating_average, review_count) VALUES
('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 20, 'Passeio histórico pelo centro da cidade', ST_SetSRID(ST_MakePoint(-34.8828, -7.1150), 4326), 50.00, 'Centro Histórico', 0, '22222222-2222-2222-2222-222222222222', 4.5, 2),
('bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb', 15, 'Trilha com cachoeira no final', ST_SetSRID(ST_MakePoint(-34.8500, -7.1500), 4326), 80.00, 'Trilha da Cachoeira', 0, '22222222-2222-2222-2222-222222222222', 0.0, 0),
('cccccccc-cccc-cccc-cccc-cccccccccccc', 10, 'Passeio de barco pelas piscinas naturais', ST_SetSRID(ST_MakePoint(-34.8213, -7.1350), 4326), 120.00, 'Piscinas Naturais', 0, '33333333-3333-3333-3333-333333333333', 0.0, 0),
('f0000000-f000-f000-f000-f00000000000', 50, 'Visita ao ponto mais oriental das Américas, onde o sol nasce primeiro no continente.', ST_SetSRID(ST_MakePoint(-34.7977, -7.1491), 4326), 0.00, 'Farol do Cabo Branco', 0, '22222222-2222-2222-2222-222222222222', 0.0, 0),
('f1111111-f111-f111-f111-f11111111111', 100, 'Famoso pôr do sol na Praia do Jacaré ao som do Bolero de Ravel tocado no saxofone.', ST_SetSRID(ST_MakePoint(-34.8569, -7.0366), 4326), 25.00, 'Pôr do Sol do Jacaré', 0, '33333333-3333-3333-3333-333333333333', 0.0, 0),
('f2222222-f222-f222-f222-f22222222222', 40, 'Passeio de catamarã até o banco de areia avermelhada que aparece na maré baixa.', ST_SetSRID(ST_MakePoint(-34.8197, -7.0258), 4326), 45.00, 'Ilha de Areia Vermelha', 0, '33333333-3333-3333-3333-333333333333', 0.0, 0),
('f3333333-f333-f333-f333-f33333333333', 200, 'O Parque Zoobotânico Arruda Câmara, conhecido como Bica, é um oásis verde no meio da cidade.', ST_SetSRID(ST_MakePoint(-34.8763, -7.1205), 4326), 2.00, 'Parque da Bica', 0, '22222222-2222-2222-2222-222222222222', 0.0, 0),
('f4444444-f444-f444-f444-f44444444444', 30, 'Passeio pelo litoral sul passando pelas famosas praias de Tambaba, Coqueirinho e Tabatinga.', ST_SetSRID(ST_MakePoint(-34.8000, -7.3000), 4326), 150.00, 'Praias do Litoral Sul', 0, '22222222-2222-2222-2222-222222222222', 0.0, 0)
ON CONFLICT (id) DO NOTHING;

INSERT INTO public.reviews (id, comment, created_at, rating, attraction_id, tourist_id) VALUES
('dddddddd-dddd-dddd-dddd-dddddddddddd', 'Excelente passeio, o guia João foi muito atencioso!', NOW() - INTERVAL '3 days', 5, 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', '44444444-4444-4444-4444-444444444444'),
('eeeeeeee-eeee-eeee-eeee-eeeeeeeeeeee', 'Passeio legal, mas choveu no dia.', NOW() - INTERVAL '2 days', 4, 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', '55555555-5555-5555-5555-555555555555')
ON CONFLICT (id) DO NOTHING;

-- 1. Horários e capacidade (attraction_slots)
INSERT INTO public.attraction_slots (id, attraction_id, start_at, end_at, capacity, booked_spots, price_override, status, version, created_at) VALUES
-- Centro Histórico (guia1 - R$ 50,00)
('a1000000-0000-0000-0000-000000000001', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', date_trunc('hour', NOW()) + INTERVAL '1 day' + INTERVAL '2 hours',  date_trunc('hour', NOW()) + INTERVAL '1 day' + INTERVAL '4 hours',  12,  2, NULL,  'OPEN',      0, NOW()),
('a1000000-0000-0000-0000-000000000002', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', date_trunc('hour', NOW()) + INTERVAL '3 days' + INTERVAL '3 hours', date_trunc('hour', NOW()) + INTERVAL '3 days' + INTERVAL '5 hours', 12,  1, NULL,  'OPEN',      0, NOW()),
('a1000000-0000-0000-0000-000000000003', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', date_trunc('hour', NOW()) + INTERVAL '5 days' + INTERVAL '2 hours', date_trunc('hour', NOW()) + INTERVAL '5 days' + INTERVAL '4 hours', 10, 10, NULL,  'OPEN',      0, NOW()),
('a1000000-0000-0000-0000-000000000004', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', date_trunc('hour', NOW()) - INTERVAL '5 days',                     date_trunc('hour', NOW()) - INTERVAL '5 days' + INTERVAL '2 hours', 10,  2, NULL,  'OPEN',      0, NOW() - INTERVAL '10 days'),

-- Trilha da Cachoeira (guia1 - R$ 80,00 / promo R$ 70,00)
('b1000000-0000-0000-0000-000000000001', 'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb', date_trunc('hour', NOW()) + INTERVAL '2 days' + INTERVAL '1 hour',  date_trunc('hour', NOW()) + INTERVAL '2 days' + INTERVAL '5 hours',  8,  0, 70.00, 'OPEN',      0, NOW()),
('b1000000-0000-0000-0000-000000000002', 'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb', date_trunc('hour', NOW()) + INTERVAL '4 days' + INTERVAL '1 hour',  date_trunc('hour', NOW()) + INTERVAL '4 days' + INTERVAL '5 hours',  8,  0, NULL,  'OPEN',      0, NOW()),
('b1000000-0000-0000-0000-000000000003', 'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb', date_trunc('hour', NOW()) + INTERVAL '7 days' + INTERVAL '1 hour',  date_trunc('hour', NOW()) + INTERVAL '7 days' + INTERVAL '5 hours',  8,  0, NULL,  'CANCELLED', 0, NOW()),

-- Piscinas Naturais (guia2 - R$ 120,00)
('c1000000-0000-0000-0000-000000000001', 'cccccccc-cccc-cccc-cccc-cccccccccccc', date_trunc('hour', NOW()) + INTERVAL '2 days' + INTERVAL '2 hours', date_trunc('hour', NOW()) + INTERVAL '2 days' + INTERVAL '5 hours', 10,  2, NULL,  'OPEN',      0, NOW()),
('c1000000-0000-0000-0000-000000000002', 'cccccccc-cccc-cccc-cccc-cccccccccccc', date_trunc('hour', NOW()) + INTERVAL '6 days' + INTERVAL '2 hours', date_trunc('hour', NOW()) + INTERVAL '6 days' + INTERVAL '5 hours', 10,  0, NULL,  'OPEN',      0, NOW()),

-- Farol do Cabo Branco (guia1 - Gratuito R$ 0,00)
('f0000001-0000-0000-0000-000000000001', 'f0000000-f000-f000-f000-f00000000000', date_trunc('hour', NOW()) + INTERVAL '1 day' + INTERVAL '5 hours',  date_trunc('hour', NOW()) + INTERVAL '1 day' + INTERVAL '6 hours' + INTERVAL '30 minutes', 30, 2, NULL, 'OPEN', 0, NOW()),
('f0000001-0000-0000-0000-000000000002', 'f0000000-f000-f000-f000-f00000000000', date_trunc('hour', NOW()) + INTERVAL '3 days' + INTERVAL '5 hours', date_trunc('hour', NOW()) + INTERVAL '3 days' + INTERVAL '6 hours' + INTERVAL '30 minutes', 30, 0, NULL, 'OPEN', 0, NOW()),

-- Pôr do Sol do Jacaré (guia2 - R$ 25,00)
('f1000001-0000-0000-0000-000000000001', 'f1111111-f111-f111-f111-f11111111111', date_trunc('hour', NOW()) + INTERVAL '2 days' + INTERVAL '6 hours', date_trunc('hour', NOW()) + INTERVAL '2 days' + INTERVAL '8 hours', 25, 4, NULL, 'OPEN', 0, NOW()),

-- Ilha de Areia Vermelha (guia2 - R$ 45,00)
('f2000001-0000-0000-0000-000000000001', 'f2222222-f222-f222-f222-f22222222222', date_trunc('hour', NOW()) + INTERVAL '3 days' + INTERVAL '1 hour',  date_trunc('hour', NOW()) + INTERVAL '3 days' + INTERVAL '4 hours', 20, 0, NULL, 'OPEN', 0, NOW()),

-- Parque da Bica (guia1 - R$ 2,00)
('f3000001-0000-0000-0000-000000000001', 'f3333333-f333-f333-f333-f33333333333', date_trunc('hour', NOW()) + INTERVAL '4 days' + INTERVAL '2 hours', date_trunc('hour', NOW()) + INTERVAL '4 days' + INTERVAL '4 hours', 40, 0, NULL, 'OPEN', 0, NOW()),

-- Praias do Litoral Sul (guia1 - R$ 150,00)
('f4000001-0000-0000-0000-000000000001', 'f4444444-f444-f444-f444-f44444444444', date_trunc('hour', NOW()) + INTERVAL '5 days' + INTERVAL '1 hour',  date_trunc('hour', NOW()) + INTERVAL '5 days' + INTERVAL '9 hours', 15, 2, NULL, 'OPEN', 0, NOW())
ON CONFLICT (id) DO NOTHING;

-- 2. Reservas em todos os estados do ciclo Pro
INSERT INTO public.reservations (id, tourist_id, attraction_id, slot_id, quantity, unit_price, total_amount, status, reserved_for, expires_at, created_at, cancelled_at) VALUES
-- turista1: Confirmada e paga (Centro Histórico, amanhã, 2 vagas = R$ 100,00)
('90000000-0000-0000-0000-000000000001', '44444444-4444-4444-4444-444444444444', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'a1000000-0000-0000-0000-000000000001', 2,  50.00, 100.00, 'CONFIRMED',       date_trunc('hour', NOW()) + INTERVAL '1 day' + INTERVAL '2 hours',  NULL,                        NOW() - INTERVAL '2 hours', NULL),
-- turista1: Aguardando pagamento com hold ativo (Centro Histórico, +3d, 1 vaga = R$ 50,00)
('90000000-0000-0000-0000-000000000002', '44444444-4444-4444-4444-444444444444', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'a1000000-0000-0000-0000-000000000002', 1,  50.00,  50.00, 'PENDING_PAYMENT', date_trunc('hour', NOW()) + INTERVAL '3 days' + INTERVAL '3 hours', NOW() + INTERVAL '14 minutes', NOW() - INTERVAL '1 minute', NULL),
-- turista1: Concluída no passado (Centro Histórico, -5d, 2 vagas = R$ 100,00)
('90000000-0000-0000-0000-000000000003', '44444444-4444-4444-4444-444444444444', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'a1000000-0000-0000-0000-000000000004', 2,  50.00, 100.00, 'COMPLETED',       date_trunc('hour', NOW()) - INTERVAL '5 days',                      NULL,                        NOW() - INTERVAL '8 days', NULL),
-- turista2: Cancelada com reembolso (Trilha da Cachoeira, 1 vaga = R$ 70,00)
('90000000-0000-0000-0000-000000000004', '55555555-5555-5555-5555-555555555555', 'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb', 'b1000000-0000-0000-0000-000000000001', 1,  70.00,  70.00, 'CANCELLED',       date_trunc('hour', NOW()) + INTERVAL '2 days' + INTERVAL '1 hour',  NULL,                        NOW() - INTERVAL '2 days', NOW() - INTERVAL '1 day'),
-- turista2: Hold expirado (Piscinas Naturais, 2 vagas = R$ 240,00)
('90000000-0000-0000-0000-000000000005', '55555555-5555-5555-5555-555555555555', 'cccccccc-cccc-cccc-cccc-cccccccccccc', 'c1000000-0000-0000-0000-000000000001', 2, 120.00, 240.00, 'EXPIRED',         date_trunc('hour', NOW()) + INTERVAL '2 days' + INTERVAL '2 hours', NOW() - INTERVAL '1 day',    NOW() - INTERVAL '1 day' - INTERVAL '15 minutes', NULL),
-- turista2: Confirmada e paga (Piscinas Naturais, 2 vagas = R$ 240,00)
('90000000-0000-0000-0000-000000000006', '55555555-5555-5555-5555-555555555555', 'cccccccc-cccc-cccc-cccc-cccccccccccc', 'c1000000-0000-0000-0000-000000000001', 2, 120.00, 240.00, 'CONFIRMED',       date_trunc('hour', NOW()) + INTERVAL '2 days' + INTERVAL '2 hours', NULL,                        NOW() - INTERVAL '4 hours', NULL),
-- turista1: Passeio gratuito auto-confirmado (Farol do Cabo Branco, 2 vagas = R$ 0,00)
('90000000-0000-0000-0000-000000000007', '44444444-4444-4444-4444-444444444444', 'f0000000-f000-f000-f000-f00000000000', 'f0000001-0000-0000-0000-000000000001', 2,   0.00,   0.00, 'CONFIRMED',       date_trunc('hour', NOW()) + INTERVAL '1 day' + INTERVAL '5 hours',  NULL,                        NOW() - INTERVAL '3 hours', NULL),
-- turista2: Confirmada e paga (Praias do Litoral Sul, 2 vagas = R$ 300,00)
('90000000-0000-0000-0000-000000000008', '55555555-5555-5555-5555-555555555555', 'f4444444-f444-f444-f444-f44444444444', 'f4000001-0000-0000-0000-000000000001', 2, 150.00, 300.00, 'CONFIRMED',       date_trunc('hour', NOW()) + INTERVAL '5 days' + INTERVAL '1 hour',  NULL,                        NOW() - INTERVAL '5 hours', NULL),
-- turista1: Confirmada e paga (Pôr do Sol do Jacaré, 4 vagas = R$ 100,00)
('90000000-0000-0000-0000-000000000009', '44444444-4444-4444-4444-444444444444', 'f1111111-f111-f111-f111-f11111111111', 'f1000001-0000-0000-0000-000000000001', 4,  25.00, 100.00, 'CONFIRMED',       date_trunc('hour', NOW()) + INTERVAL '2 days' + INTERVAL '6 hours', NULL,                        NOW() - INTERVAL '6 hours', NULL)
ON CONFLICT (id) DO NOTHING;

-- 3. Pagamentos e Reembolsos (sem dados de cartão)
INSERT INTO public.payments (id, reservation_id, provider, provider_preference_id, provider_payment_id, status, amount, currency, checkout_url, refund_id, paid_at, refunded_at, created_at, updated_at) VALUES
('70000000-0000-0000-0000-000000000001', '90000000-0000-0000-0000-000000000001', 'MOCK', 'mock-pref-seed-1', 'mock-pay-seed-1', 'APPROVED', 100.00, 'BRL', 'http://localhost:5173/reservations/90000000-0000-0000-0000-000000000001/payment-return?mock=true', NULL, NOW() - INTERVAL '2 hours', NULL, NOW() - INTERVAL '2 hours', NOW() - INTERVAL '2 hours'),
('70000000-0000-0000-0000-000000000002', '90000000-0000-0000-0000-000000000002', 'MOCK', 'mock-pref-seed-2', NULL,              'CREATED',   50.00, 'BRL', 'http://localhost:5173/reservations/90000000-0000-0000-0000-000000000002/payment-return?mock=true', NULL, NULL, NULL, NOW() - INTERVAL '1 minute', NOW() - INTERVAL '1 minute'),
('70000000-0000-0000-0000-000000000003', '90000000-0000-0000-0000-000000000003', 'MOCK', 'mock-pref-seed-3', 'mock-pay-seed-3', 'APPROVED', 100.00, 'BRL', 'http://localhost:5173/reservations/90000000-0000-0000-0000-000000000003/payment-return?mock=true', NULL, NOW() - INTERVAL '8 days', NULL, NOW() - INTERVAL '8 days', NOW() - INTERVAL '8 days'),
('70000000-0000-0000-0000-000000000004', '90000000-0000-0000-0000-000000000004', 'MOCK', 'mock-pref-seed-4', 'mock-pay-seed-4', 'REFUNDED',  70.00, 'BRL', 'http://localhost:5173/reservations/90000000-0000-0000-0000-000000000004/payment-return?mock=true', 'mock-refund-seed-4', NOW() - INTERVAL '2 days', NOW() - INTERVAL '1 day', NOW() - INTERVAL '2 days', NOW() - INTERVAL '1 day'),
('70000000-0000-0000-0000-000000000005', '90000000-0000-0000-0000-000000000005', 'MOCK', 'mock-pref-seed-5', NULL,              'EXPIRED',  240.00, 'BRL', 'http://localhost:5173/reservations/90000000-0000-0000-0000-000000000005/payment-return?mock=true', NULL, NULL, NULL, NOW() - INTERVAL '1 day' - INTERVAL '15 minutes', NOW() - INTERVAL '1 day'),
('70000000-0000-0000-0000-000000000006', '90000000-0000-0000-0000-000000000006', 'MOCK', 'mock-pref-seed-6', 'mock-pay-seed-6', 'APPROVED', 240.00, 'BRL', 'http://localhost:5173/reservations/90000000-0000-0000-0000-000000000006/payment-return?mock=true', NULL, NOW() - INTERVAL '4 hours', NULL, NOW() - INTERVAL '4 hours', NOW() - INTERVAL '4 hours'),
('70000000-0000-0000-0000-000000000008', '90000000-0000-0000-0000-000000000008', 'MOCK', 'mock-pref-seed-8', 'mock-pay-seed-8', 'APPROVED', 300.00, 'BRL', 'http://localhost:5173/reservations/90000000-0000-0000-0000-000000000008/payment-return?mock=true', NULL, NOW() - INTERVAL '5 hours', NULL, NOW() - INTERVAL '5 hours', NOW() - INTERVAL '5 hours'),
('70000000-0000-0000-0000-000000000009', '90000000-0000-0000-0000-000000000009', 'MOCK', 'mock-pref-seed-9', 'mock-pay-seed-9', 'APPROVED', 100.00, 'BRL', 'http://localhost:5173/reservations/90000000-0000-0000-0000-000000000009/payment-return?mock=true', NULL, NOW() - INTERVAL '6 hours', NULL, NOW() - INTERVAL '6 hours', NOW() - INTERVAL '6 hours')
ON CONFLICT (id) DO NOTHING;

-- 4. Trilha de auditoria append-only (reservation_events)
INSERT INTO public.reservation_events (id, reservation_id, event_type, from_status, to_status, actor_type, actor_id, reason, metadata, created_at) VALUES
-- res-1
('80000000-0000-0000-0000-000000000001', '90000000-0000-0000-0000-000000000001', 'HOLD_CREATED',     NULL,              'PENDING_PAYMENT', 'TOURIST', '44444444-4444-4444-4444-444444444444', 'Reserva criada com hold para pagamento', '{"quantity":2,"totalAmount":"100.00"}'::jsonb, NOW() - INTERVAL '2 hours' - INTERVAL '3 minutes'),
('80000000-0000-0000-0000-000000000002', '90000000-0000-0000-0000-000000000001', 'CHECKOUT_CREATED', 'PENDING_PAYMENT', 'PENDING_PAYMENT', 'TOURIST', '44444444-4444-4444-4444-444444444444', 'Sessão de checkout criada',               '{"provider":"MOCK"}'::jsonb, NOW() - INTERVAL '2 hours' - INTERVAL '2 minutes'),
('80000000-0000-0000-0000-000000000003', '90000000-0000-0000-0000-000000000001', 'PAYMENT_APPROVED', 'PENDING_PAYMENT', 'CONFIRMED',       'WEBHOOK', NULL,                                   'Pagamento aprovado via webhook',          '{"providerPaymentId":"mock-pay-seed-1"}'::jsonb, NOW() - INTERVAL '2 hours'),

-- res-2
('80000000-0000-0000-0000-000000000004', '90000000-0000-0000-0000-000000000002', 'HOLD_CREATED',     NULL,              'PENDING_PAYMENT', 'TOURIST', '44444444-4444-4444-4444-444444444444', 'Reserva criada com hold para pagamento', '{"quantity":1,"totalAmount":"50.00"}'::jsonb, NOW() - INTERVAL '1 minute'),
('80000000-0000-0000-0000-000000000005', '90000000-0000-0000-0000-000000000002', 'CHECKOUT_CREATED', 'PENDING_PAYMENT', 'PENDING_PAYMENT', 'TOURIST', '44444444-4444-4444-4444-444444444444', 'Sessão de checkout criada',               '{"provider":"MOCK"}'::jsonb, NOW() - INTERVAL '50 seconds'),

-- res-3
('80000000-0000-0000-0000-000000000006', '90000000-0000-0000-0000-000000000003', 'HOLD_CREATED',          NULL,              'PENDING_PAYMENT', 'TOURIST', '44444444-4444-4444-4444-444444444444', 'Reserva criada com hold para pagamento', '{}'::jsonb, NOW() - INTERVAL '8 days'),
('80000000-0000-0000-0000-000000000007', '90000000-0000-0000-0000-000000000003', 'PAYMENT_APPROVED',      'PENDING_PAYMENT', 'CONFIRMED',       'WEBHOOK', NULL,                                   'Pagamento aprovado via webhook',          '{}'::jsonb, NOW() - INTERVAL '8 days' + INTERVAL '2 minutes'),
('80000000-0000-0000-0000-000000000008', '90000000-0000-0000-0000-000000000003', 'RESERVATION_COMPLETED', 'CONFIRMED',       'COMPLETED',       'GUIDE',   '22222222-2222-2222-2222-222222222222', 'Passeio concluído pelo guia',             '{}'::jsonb, NOW() - INTERVAL '4 days'),

-- res-4
('80000000-0000-0000-0000-000000000009', '90000000-0000-0000-0000-000000000004', 'HOLD_CREATED',         NULL,              'PENDING_PAYMENT', 'TOURIST', '55555555-5555-5555-5555-555555555555', 'Reserva criada com hold para pagamento', '{}'::jsonb, NOW() - INTERVAL '2 days'),
('80000000-0000-0000-0000-000000000010', '90000000-0000-0000-0000-000000000004', 'PAYMENT_APPROVED',     'PENDING_PAYMENT', 'CONFIRMED',       'WEBHOOK', NULL,                                   'Pagamento aprovado via webhook',          '{}'::jsonb, NOW() - INTERVAL '2 days' + INTERVAL '3 minutes'),
('80000000-0000-0000-0000-000000000011', '90000000-0000-0000-0000-000000000004', 'REFUND_EXECUTED',      'CONFIRMED',       'CONFIRMED',       'TOURIST', '55555555-5555-5555-5555-555555555555', 'Reembolso automático por cancelamento >= 24h', '{"refundId":"mock-refund-seed-4","amount":"70.00"}'::jsonb, NOW() - INTERVAL '1 day'),
('80000000-0000-0000-0000-000000000012', '90000000-0000-0000-0000-000000000004', 'CANCELLED_BY_TOURIST', 'CONFIRMED',       'CANCELLED',       'TOURIST', '55555555-5555-5555-5555-555555555555', 'Cancelada pelo turista com reembolso',    '{}'::jsonb, NOW() - INTERVAL '1 day'),

-- res-5
('80000000-0000-0000-0000-000000000013', '90000000-0000-0000-0000-000000000005', 'HOLD_CREATED', NULL,              'PENDING_PAYMENT', 'TOURIST', '55555555-5555-5555-5555-555555555555', 'Reserva criada com hold para pagamento', '{}'::jsonb, NOW() - INTERVAL '1 day' - INTERVAL '15 minutes'),
('80000000-0000-0000-0000-000000000014', '90000000-0000-0000-0000-000000000005', 'HOLD_EXPIRED', 'PENDING_PAYMENT', 'EXPIRED',         'SYSTEM',  NULL,                                   'Tempo limite de pagamento expirado',      '{"releasedSpots":2}'::jsonb, NOW() - INTERVAL '1 day'),

-- res-6, res-7, res-8, res-9
('80000000-0000-0000-0000-000000000015', '90000000-0000-0000-0000-000000000006', 'PAYMENT_APPROVED',           'PENDING_PAYMENT', 'CONFIRMED', 'WEBHOOK', NULL,                                   'Pagamento aprovado via webhook',          '{}'::jsonb, NOW() - INTERVAL '4 hours'),
('80000000-0000-0000-0000-000000000016', '90000000-0000-0000-0000-000000000007', 'RESERVATION_CONFIRMED_FREE', NULL,              'CONFIRMED', 'TOURIST', '44444444-4444-4444-4444-444444444444', 'Reserva gratuita confirmada automaticamente', '{"quantity":2}'::jsonb, NOW() - INTERVAL '3 hours'),
('80000000-0000-0000-0000-000000000017', '90000000-0000-0000-0000-000000000008', 'PAYMENT_APPROVED',           'PENDING_PAYMENT', 'CONFIRMED', 'WEBHOOK', NULL,                                   'Pagamento aprovado via webhook',          '{}'::jsonb, NOW() - INTERVAL '5 hours'),
('80000000-0000-0000-0000-000000000018', '90000000-0000-0000-0000-000000000009', 'PAYMENT_APPROVED',           'PENDING_PAYMENT', 'CONFIRMED', 'WEBHOOK', NULL,                                   'Pagamento aprovado via webhook',          '{}'::jsonb, NOW() - INTERVAL '6 hours')
ON CONFLICT (id) DO NOTHING;

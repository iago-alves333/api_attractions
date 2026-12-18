import http from 'k6/http';
import { check, fail } from 'k6';
import { Counter } from 'k6/metrics';
import { BASE_URL, login, registerTourist, uuidLike } from './lib/auth.js';

const CAPACITY = Number(__ENV.SLOT_CAPACITY || 5);
const VUS = Number(__ENV.CONTENTION_VUS || 15);
const GUIDE_EMAIL = __ENV.GUIDE_EMAIL || 'guia1@titureco.com';
const GUIDE_PASSWORD = __ENV.GUIDE_PASSWORD || 'senha123';
const GUIDE_ID = __ENV.GUIDE_ID || '22222222-2222-2222-2222-222222222222';

const bookingCreated201 = new Counter('booking_created_201');
const bookingConflict409 = new Counter('booking_conflict_409');
const bookingRateLimited429 = new Counter('booking_rate_limited_429');
const bookingServerError5xx = new Counter('booking_server_error_5xx');
const idempotencyVerified = new Counter('idempotency_verified');

export const options = {
  scenarios: {
    concurrent_booking: {
      executor: 'per-vu-iterations',
      vus: VUS,
      iterations: 1,
      maxDuration: '60s',
    },
  },
  thresholds: {
    booking_server_error_5xx: ['count==0'],
    booking_created_201: [`count<=${CAPACITY}`],
    checks: ['rate>0.99'],
  },
};

function futureLocalDateTime(daysAhead, hour) {
  const d = new Date(Date.now() + daysAhead * 86_400_000);
  const pad = (n) => String(n).padStart(2, '0');
  return `${d.getUTCFullYear()}-${pad(d.getUTCMonth() + 1)}-${pad(d.getUTCDate())}T${pad(hour)}:00:00`;
}

export function setup() {
  const guideToken = login(GUIDE_EMAIL, GUIDE_PASSWORD);
  const authHeaders = {
    Authorization: `Bearer ${guideToken}`,
    'Content-Type': 'application/json',
  };

  const attractionsRes = http.get(`${BASE_URL}/api/v1/attractions?size=20&guideId=${GUIDE_ID}`, {
    tags: { name: 'setup_list_attractions' },
  });
  if (attractionsRes.status !== 200) {
    fail(`Failed to list attractions: status=${attractionsRes.status} body=${attractionsRes.body}`);
  }
  const attractions = attractionsRes.json().content || [];
  if (attractions.length === 0) {
    fail(`No attractions found for guide ${GUIDE_ID}`);
  }
  const attractionId = attractions[0].id;

  // Ensure endAt matches the same day as startAt.
  const daysAhead = 25 + Math.floor(Math.random() * 20);
  const slotBody = JSON.stringify({
    startAt: futureLocalDateTime(daysAhead, 10),
    endAt: futureLocalDateTime(daysAhead, 12),
    capacity: CAPACITY,
    priceOverride: 50.0,
  });

  const slotRes = http.post(
    `${BASE_URL}/api/v1/attractions/${attractionId}/slots`,
    slotBody,
    { headers: authHeaders, tags: { name: 'setup_create_slot' } },
  );
  if (slotRes.status !== 201) {
    fail(`Failed to create test slot: status=${slotRes.status} body=${slotRes.body}`);
  }
  const slot = slotRes.json();

  const prefix = `lt${Date.now()}`;
  const tokens = [];
  for (let i = 0; i < VUS; i++) {
    tokens.push(registerTourist(prefix, i).token);
  }

  return {
    guideToken,
    attractionId,
    slotId: slot.id,
    capacity: CAPACITY,
    tokens,
  };
}

export default function (data) {
  const token = data.tokens[(__VU - 1) % data.tokens.length];
  const idemKey = uuidLike(__VU, __ITER);
  const payload = JSON.stringify({ slotId: data.slotId, quantity: 1 });
  const headers = {
    Authorization: `Bearer ${token}`,
    'Content-Type': 'application/json',
    'Idempotency-Key': idemKey,
  };

  const res = http.post(`${BASE_URL}/api/v1/reservations`, payload, {
    headers,
    tags: { name: 'booking_create' },
  });

  if (res.status === 201) {
    bookingCreated201.add(1);
    const firstId = res.json().id;

    // Replay the exact same request with the same Idempotency-Key to prove zero duplication.
    const replay = http.post(`${BASE_URL}/api/v1/reservations`, payload, {
      headers,
      tags: { name: 'booking_idempotency_replay' },
    });
    const okReplay = check(replay, {
      'idempotency replay returns 200 or 201': (r) => r.status === 200 || r.status === 201,
      'idempotency replay returns same reservation id': (r) => {
        try {
          return r.json().id === firstId;
        } catch {
          return false;
        }
      },
    });
    if (okReplay) {
      idempotencyVerified.add(1);
    }
  } else if (res.status === 409) {
    bookingConflict409.add(1);
  } else if (res.status === 429) {
    bookingRateLimited429.add(1);
  } else if (res.status >= 500) {
    bookingServerError5xx.add(1);
  }

  check(res, {
    'no 5xx server error': (r) => r.status < 500,
    'expected booking outcome (201/409/429)': (r) =>
      r.status === 201 || r.status === 409 || r.status === 429,
  });
}

export function teardown(data) {
  const listRes = http.get(`${BASE_URL}/api/v1/attractions/${data.attractionId}/slots`, {
    tags: { name: 'teardown_list_slots' },
  });
  if (listRes.status === 200) {
    const slots = listRes.json() || [];
    const target = slots.find((s) => s.id === data.slotId);
    if (target) {
      console.log(
        `Slot ${target.id} final state: capacity=${target.capacity} bookedSpots=${target.bookedSpots} remainingSpots=${target.remainingSpots}`,
      );
      if (target.remainingSpots < 0 || target.bookedSpots > target.capacity) {
        fail(`OVERSELL DETECTED: bookedSpots=${target.bookedSpots} capacity=${target.capacity} remainingSpots=${target.remainingSpots}`);
      }
    }
  }

  // Cancel test slot to leave database clean.
  http.patch(
    `${BASE_URL}/api/v1/attractions/${data.attractionId}/slots/${data.slotId}/cancel`,
    null,
    {
      headers: { Authorization: `Bearer ${data.guideToken}` },
      tags: { name: 'teardown_cancel_slot' },
    },
  );
}

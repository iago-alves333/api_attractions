import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';
import { BASE_URL } from './lib/auth.js';

const ORIGIN = __ENV.CORS_ORIGIN || 'http://localhost:5173';
const ratelimit429Hits = new Counter('ratelimit_429_hits');
const gateway5xx = new Counter('gateway_5xx');

export const options = {
  scenarios: {
    booking_rate_limit_burst: {
      executor: 'shared-iterations',
      vus: 5,
      iterations: 30,
      maxDuration: '30s',
    },
  },
  thresholds: {
    ratelimit_429_hits: ['count>=5'],
    gateway_5xx: ['count==0'],
    checks: ['rate>0.99'],
  },
};

export default function () {
  // No JWT required: gateway applies booking rate limit before proxying upstream.
  const res = http.post(
    `${BASE_URL}/api/v1/reservations`,
    JSON.stringify({ slotId: '00000000-0000-0000-0000-000000000000', quantity: 1 }),
    {
      headers: {
        'Content-Type': 'application/json',
        Origin: ORIGIN,
      },
      tags: { name: 'gateway_ratelimit_probe' },
    },
  );

  if (res.status >= 500) {
    gateway5xx.add(1);
  }

  if (res.status === 429) {
    ratelimit429Hits.add(1);
    check(res, {
      '429 has Retry-After >= 1': (r) => Number(r.headers['Retry-After']) >= 1,
      '429 has X-RateLimit-Remaining 0': (r) => r.headers['X-Ratelimit-Remaining'] === '0',
      '429 echoes Access-Control-Allow-Origin': (r) => r.headers['Access-Control-Allow-Origin'] === ORIGIN,
    });
  } else {
    check(res, {
      'non-429 response is not 5xx': (r) => r.status < 500,
    });
  }
}

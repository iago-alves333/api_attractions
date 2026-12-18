import http from 'k6/http';
import { check, sleep } from 'k6';
import { BASE_URL } from './lib/auth.js';

const PEAK_VUS = Number(__ENV.PEAK_VUS || 20);

export const options = {
  scenarios: {
    nearby_geo_search: {
      executor: 'ramping-vus',
      startVUs: 0,
      stages: [
        { duration: '10s', target: PEAK_VUS },
        { duration: '20s', target: PEAK_VUS },
        { duration: '5s', target: 0 },
      ],
      gracefulRampDown: '5s',
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<300', 'p(99)<600'],
    checks: ['rate>0.99'],
  },
};

export default function () {
  // Small jitter around João Pessoa (-7.12, -34.84) to exercise PostGIS GIST spatial lookup.
  const lat = (-7.12 + (Math.random() - 0.5) * 0.04).toFixed(5);
  const lon = (-34.84 + (Math.random() - 0.5) * 0.04).toFixed(5);
  const url = `${BASE_URL}/api/v1/attractions/nearby?lat=${lat}&lon=${lon}&radiusKm=15&page=0&size=20`;

  const res = http.get(url, { tags: { name: 'attractions_nearby' } });

  check(res, {
    'status is 200': (r) => r.status === 200,
    'content is array': (r) => {
      try {
        const body = r.json();
        return Array.isArray(body.content);
      } catch {
        return false;
      }
    },
  });

  sleep(0.1);
}

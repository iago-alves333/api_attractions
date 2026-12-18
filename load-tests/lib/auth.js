import http from 'k6/http';
import { fail } from 'k6';

export const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';

const JSON_HEADERS = { 'Content-Type': 'application/json' };

export function login(email, password) {
  const res = http.post(
    `${BASE_URL}/api/v1/auth/login`,
    JSON.stringify({ email, password }),
    { headers: JSON_HEADERS, tags: { name: 'auth_login' } },
  );
  if (res.status !== 200) {
    fail(`Login failed for ${email}: status=${res.status} body=${res.body}`);
  }
  const body = res.json();
  if (!body.accessToken) {
    fail(`Login response missing accessToken for ${email}`);
  }
  return body.accessToken;
}

export function registerTourist(prefix, idx) {
  const email = `${prefix}-${Date.now()}-${idx}@loadtest.titureco.com`;
  const password = __ENV.LOADTEST_USER_PASSWORD || 'LoadTest@123';
  const name = `Turista Carga ${idx}`;

  const regRes = http.post(
    `${BASE_URL}/api/v1/auth/register`,
    JSON.stringify({ name, email, password }),
    { headers: JSON_HEADERS, tags: { name: 'auth_register' } },
  );
  if (regRes.status !== 201) {
    fail(`Register failed for ${email}: status=${regRes.status} body=${regRes.body}`);
  }

  const token = login(email, password);
  return { email, token };
}

export function uuidLike(vu, iter) {
  const rand = Math.random().toString(36).slice(2, 10);
  return `k6-${Date.now()}-${vu}-${iter}-${rand}`;
}

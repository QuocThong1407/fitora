import http from 'k6/http';
import { check, fail } from 'k6';
import { Counter, Rate, Trend } from 'k6/metrics';

const BASE_URL = (__ENV.BASE_URL || 'http://host.docker.internal:8082').replace(/\/+$/, '');
const SCENARIO = (__ENV.SCENARIO || 'smoke').toLowerCase();
const MODE = (__ENV.MODE || 'mixed').toLowerCase();
const DISTINCT_USERS = Math.max(1, parseInt(__ENV.DISTINCT_USERS || '25', 10));
const RATE_RPS = Math.max(1, parseInt(__ENV.RATE_RPS || '5', 10));
const DURATION = __ENV.DURATION || '60s';
const OVERLOAD_VUS = Math.max(2, parseInt(__ENV.OVERLOAD_VUS || '30', 10));

const http200 = new Counter('fitora_http_200');
const http409Busy = new Counter('fitora_http_409_busy');
const http503Overloaded = new Counter('fitora_http_503_overloaded');
const http429RateLimit = new Counter('fitora_http_429_ratelimit');
const httpOtherErrors = new Counter('fitora_http_other_errors');
const syncDuration = new Trend('fitora_sync_duration', true);
const streamDuration = new Trend('fitora_stream_duration', true);
const unexpectedErrorRate = new Rate('fitora_unexpected_error_rate');

const PROMPTS = [
  'outfit goi y trang phuc di lam lich su',
  'goi y phoi do cuoi tuan nang dong',
  'tu van phong cach trang phuc dao pho',
  'goi y outfit toi gian thanh lich',
  'phoi do cong so tre trung'
];

function buildScenarios() {
  if (SCENARIO === 'smoke') {
    return {
      smoke: {
        executor: 'constant-arrival-rate',
        rate: 3,
        timeUnit: '1s',
        duration: '20s',
        preAllocatedVUs: 8,
        maxVUs: 20,
      },
    };
  }
  if (SCENARIO === 'baseline') {
    return {
      baseline: {
        executor: 'ramping-arrival-rate',
        startRate: Math.max(1, Math.floor(RATE_RPS / 2)),
        timeUnit: '1s',
        preAllocatedVUs: Math.max(10, RATE_RPS * 3),
        maxVUs: Math.max(30, RATE_RPS * 8),
        stages: [
          { target: RATE_RPS, duration: '15s' },
          { target: RATE_RPS, duration: DURATION },
          { target: 0, duration: '10s' },
        ],
      },
    };
  }
  if (SCENARIO === 'ramp') {
    return {
      ramp: {
        executor: 'ramping-arrival-rate',
        startRate: 2,
        timeUnit: '1s',
        preAllocatedVUs: 20,
        maxVUs: 100,
        stages: [
          { target: 5, duration: '30s' },
          { target: 15, duration: '30s' },
          { target: 30, duration: '30s' },
          { target: 50, duration: '30s' },
          { target: 0, duration: '15s' },
        ],
      },
    };
  }
  if (SCENARIO === 'overload') {
    return {
      overload: {
        executor: 'ramping-vus',
        startVUs: 4,
        stages: [
          { duration: '10s', target: 4 },
          { duration: '20s', target: OVERLOAD_VUS },
          { duration: '15s', target: 4 },
        ],
        gracefulRampDown: '10s',
      },
    };
  }
  fail(`Unsupported SCENARIO=${SCENARIO}; expected smoke|baseline|ramp|overload`);
}

function buildThresholds() {
  const thresholds = {
    fitora_unexpected_error_rate: ['rate<0.01'],
  };
  if (SCENARIO === 'smoke' || SCENARIO === 'baseline') {
    thresholds['http_req_duration{status:200}'] = ['p(95)<2000'];
  }
  return thresholds;
}

export const options = {
  scenarios: buildScenarios(),
  thresholds: buildThresholds(),
};

export function setup() {
  const runTag = `${Date.now()}-${Math.floor(Math.random() * 100000)}`;
  const users = [];
  for (let i = 0; i < DISTINCT_USERS; i++) {
    const payload = JSON.stringify({
      email: `k6-${runTag}-${i}@example.invalid`,
      password: `K6-pass-${i}-12345`,
    });
    const res = http.post(`${BASE_URL}/api/auth/register`, payload, {
      headers: { 'Content-Type': 'application/json' },
      tags: { endpoint: 'auth_register' },
    });
    if (res.status !== 201) {
      fail(`Setup registration failed for user ${i}: HTTP ${res.status}`);
    }
    const token = res.json('accessToken');
    if (!token) {
      fail(`Setup registration missing accessToken for user ${i}`);
    }
    users.push({ token });
  }
  return { users };
}

function pickMode() {
  if (MODE === 'sync') return 'sync';
  if (MODE === 'stream') return 'stream';
  return Math.random() < 0.7 ? 'sync' : 'stream';
}

function readProblemCode(res) {
  try {
    return res.json('code') || '';
  } catch (_) {
    return '';
  }
}

export default function (data) {
  const user = data.users[(__VU - 1) % data.users.length];
  const prompt = PROMPTS[(__ITER + __VU) % PROMPTS.length];
  const mode = pickMode();
  const path = mode === 'stream' ? '/api/chat/stream' : '/api/chat';
  const headers = {
    'Content-Type': 'application/json',
    Authorization: `Bearer ${user.token}`,
  };
  if (mode === 'stream') {
    headers.Accept = 'text/event-stream';
  }

  const res = http.post(`${BASE_URL}${path}`, JSON.stringify({ message: prompt }), {
    headers,
    timeout: '65s',
    tags: { endpoint: mode === 'stream' ? 'chat_stream' : 'chat_sync' },
  });

  if (res.status === 200) {
    let ok = true;
    if (mode === 'stream') {
      const contentType = String(res.headers['Content-Type'] || res.headers['content-type'] || '');
      const body = String(res.body || '');
      ok = check(res, {
        'stream content-type is sse': () => contentType.startsWith('text/event-stream'),
        'stream has run_started': () => body.includes('run_started'),
        'stream has completed': () => body.includes('completed'),
      });
      streamDuration.add(res.timings.duration);
    } else {
      ok = check(res, {
        'sync has runId': (r) => Boolean(r.json('runId')),
      });
      syncDuration.add(res.timings.duration);
    }
    if (ok) {
      http200.add(1);
      unexpectedErrorRate.add(false);
    } else {
      httpOtherErrors.add(1);
      unexpectedErrorRate.add(true);
    }
    return;
  }

  const code = readProblemCode(res);
  if (res.status === 409 && code === 'CONVERSATION_BUSY') {
    http409Busy.add(1);
    unexpectedErrorRate.add(false);
    return;
  }
  if (res.status === 503 && code === 'RUN_OVERLOADED') {
    http503Overloaded.add(1);
    unexpectedErrorRate.add(false);
    return;
  }
  if (res.status === 429 && code === 'RATE_LIMIT_EXCEEDED') {
    http429RateLimit.add(1);
    unexpectedErrorRate.add(false);
    return;
  }

  httpOtherErrors.add(1);
  unexpectedErrorRate.add(true);
}

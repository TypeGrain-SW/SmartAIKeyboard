// Test doubles for the Worker's bindings (#248): D1, R2 (#336), the rate limiters, the waitUntil
// context and GitHub's API. No dependencies: the D1 fake runs the real schema.sql on Node's built-in SQLite.

import { DatabaseSync } from 'node:sqlite';
import { readFileSync, readdirSync } from 'node:fs';

const SCHEMA = new URL('../schema.sql', import.meta.url);
const MIGRATIONS = new URL('../migrations/', import.meta.url);

/** schema.sql, then each migration in name order (0001_..., 0002_...), as they are applied for real. */
function allSql() {
  const migrations = readdirSync(MIGRATIONS).filter((name) => name.endsWith('.sql')).sort();
  return [readFileSync(SCHEMA, 'utf8'), ...migrations.map((name) => readFileSync(new URL(name, MIGRATIONS), 'utf8'))];
}

/** Runs a bound statement synchronously, for batch. */
const RUN = Symbol('run');

/**
 * An in-memory D1 database with schema.sql and the migrations applied. Implements the part of the
 * D1 API the Worker uses: prepare, bind, first, all, run and batch (one transaction), with D1's
 * result shapes.
 */
export function fakeD1() {
  const sqlite = new DatabaseSync(':memory:');
  for (const sql of allSql()) sqlite.exec(sql);
  const runResult = (sql, params) => {
    const { changes, lastInsertRowid } = sqlite.prepare(sql).run(...params);
    return { success: true, results: [], meta: { changes: Number(changes), last_row_id: Number(lastInsertRowid) } };
  };
  const statement = (sql, params) => ({
    [RUN]: () => runResult(sql, params),
    bind: (...args) => statement(sql, args),
    async first(column) {
      const row = sqlite.prepare(sql).get(...params);
      if (row === undefined) return null;
      const plain = { ...row };
      return column === undefined ? plain : plain[column];
    },
    async all() {
      const results = sqlite.prepare(sql).all(...params).map((row) => ({ ...row }));
      return { success: true, results, meta: {} };
    },
    async run() {
      return runResult(sql, params);
    },
  });
  return {
    prepare: (sql) => statement(sql, []),
    async batch(statements) {
      sqlite.exec('BEGIN');
      try {
        const results = statements.map((s) => s[RUN]());
        sqlite.exec('COMMIT');
        return results;
      } catch (e) {
        sqlite.exec('ROLLBACK');
        throw e;
      }
    },
    /** Direct SQL for checks in tests. */
    query: (sql, ...params) => sqlite.prepare(sql).all(...params).map((row) => ({ ...row })),
  };
}

/**
 * [db] whose writes matching [match] fail, [times] times (all, by default) until heal(): a D1 that
 * drops one kind of write.
 */
export function flakyD1(db, match, times = Infinity) {
  let left = times;
  const wrap = (stmt, sql) => ({
    ...stmt,
    bind: (...args) => wrap(stmt.bind(...args), sql),
    async run() {
      if (match.test(sql) && left > 0) {
        left--;
        throw new Error('D1 write failed');
      }
      return stmt.run();
    },
  });
  return {
    ...db,
    prepare: (sql) => wrap(db.prepare(sql), sql),
    heal() {
      left = 0;
    },
  };
}

/** A D1 database that fails every call, like an outage. */
export function brokenD1() {
  const fail = async () => { throw new Error('D1 is down'); };
  const statement = { bind: () => statement, first: fail, all: fail, run: fail };
  return { prepare: () => statement, batch: fail };
}

/** A rate limiter that lets [allowed] calls through per key, then refuses. Records each key. */
export function fakeLimiter(allowed = Infinity) {
  const counts = new Map();
  return {
    keys: [],
    async limit({ key }) {
      this.keys.push(key);
      const count = (counts.get(key) ?? 0) + 1;
      counts.set(key, count);
      return { success: count <= allowed };
    },
  };
}

/**
 * An R2 bucket in memory, for the calls the relay makes: put (with an `If-None-Match: *` condition),
 * head, get, list and delete (#336); each write gets a new ETag (#338). [now] gives each object's upload time; [failing] names the calls
 * that throw ("put", "head", "get", "list", "delete"); `puts` counts the writes made; `beforePut`, when
 * set, runs (and is awaited) at the start of every put, before its condition is checked.
 */
export function fakeR2({ now = () => Date.now(), failing = [] } = {}) {
  const objects = new Map();
  const fail = new Set(failing);
  const check = (kind) => { if (fail.has(kind)) throw new Error(`R2 ${kind} failed`); };
  const onlyIfAbsent = (onlyIf) => {
    const value = onlyIf instanceof Headers ? onlyIf.get('if-none-match') : onlyIf?.etagDoesNotMatch;
    return value === '*';
  };
  const toBytes = async (value) => {
    if (value instanceof Uint8Array) return new Uint8Array(value);
    if (value instanceof ArrayBuffer) return new Uint8Array(value.slice(0));
    if (typeof value === 'string') return new TextEncoder().encode(value);
    return new Uint8Array(await new Response(value).arrayBuffer());
  };
  let version = 0;
  const meta = (key, o) => ({
    key, size: o.bytes.byteLength, uploaded: new Date(o.uploaded), httpMetadata: o.httpMetadata, customMetadata: o.customMetadata,
    etag: o.etag, httpEtag: `"${o.etag}"`,
  });
  const bucket = {
    objects,
    puts: 0,
    beforePut: null,
    async put(key, value, options = {}) {
      const bytes = await toBytes(value);
      if (bucket.beforePut) await bucket.beforePut(key);
      check('put');
      if (onlyIfAbsent(options.onlyIf) && objects.has(key)) return null;
      const o = { bytes, uploaded: now(), httpMetadata: options.httpMetadata ?? {}, customMetadata: options.customMetadata ?? {}, etag: `v${++version}` };
      objects.set(key, o);
      bucket.puts++;
      return meta(key, o);
    },
    async head(key) {
      check('head');
      const o = objects.get(key);
      return o ? meta(key, o) : null;
    },
    async get(key) {
      check('get');
      const o = objects.get(key);
      if (!o) return null;
      const bytes = o.bytes;
      return { ...meta(key, o), body: new Blob([bytes]).stream(), arrayBuffer: async () => bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength) };
    },
    async list({ prefix = '', cursor, limit = 1000 } = {}) {
      check('list');
      // The cursor is the last key of the page before, so deleting listed objects skips nothing.
      const keys = [...objects.keys()].filter((k) => k.startsWith(prefix) && (!cursor || k > cursor)).sort();
      const page = keys.slice(0, limit);
      const truncated = keys.length > limit;
      return { objects: page.map((k) => meta(k, objects.get(k))), truncated, cursor: truncated ? page.at(-1) : undefined, delimitedPrefixes: [] };
    },
    async delete(keys) {
      check('delete');
      for (const key of Array.isArray(keys) ? keys : [keys]) objects.delete(key);
    },
  };
  return bucket;
}

/** The `ctx` of a fetch: keeps the waitUntil promises so a test can wait for them. */
export function fakeContext() {
  const pending = [];
  return {
    waitUntil: (promise) => { pending.push(promise); },
    settle: () => Promise.all(pending),
  };
}

/**
 * GitHub's REST API, for the calls the relay makes: create an issue, list issues, comment on one,
 * put a file. [failing] names the calls that answer 500 ("issue", "list", "comment", "file"); [lost]
 * those that take effect but whose answer never arrives (the fetch throws). Records every request,
 * and keeps the issues made.
 */
export function fakeGithub({ failing = [], lost = [], firstIssue = 300, clock = () => Date.now(), refuseDeletes: refuseAtStart = false } = {}) {
  let deleteError = refuseAtStart ? 'FORBIDDEN' : null;
  let emptyDeletes = false;
  const calls = [];
  const issues = [];
  let nextIssue = firstIssue;
  const fail = new Set(failing);
  const lose = new Set(lost);
  const held = new Set();
  let openGate = () => {};
  let gate = Promise.resolve();
  const answer = (status, body) => new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json' } });
  async function fetch(input, init = {}) {
    const url = new URL(typeof input === 'string' ? input : input.url);
    const body = init.body ? JSON.parse(init.body) : null;
    const call = { method: init.method ?? 'GET', path: url.pathname, query: url.searchParams, headers: new Headers(init.headers), body };
    calls.push(call);
    const kind = callKind(call);
    if (kind === null) return answer(404, { message: 'Not Found' });
    if (held.has(kind)) await gate;
    if (fail.has(kind)) return answer(500, { message: 'Server Error' });
    let response = answer(201, {});
    if (kind === 'issue') {
      const number = nextIssue++;
      const issue = {
        number, title: body.title, body: body.body, labels: body.labels, state: 'open',
        node_id: `I_${number}`, created_at: new Date(clock()).toISOString(),
      };
      issues.push(issue);
      response = answer(201, { number: issue.number });
    } else if (kind === 'list' || kind === 'labelled') {
      const perPage = Number(url.searchParams.get('per_page') ?? 30);
      const page = Number(url.searchParams.get('page') ?? 1);
      const wanted = url.searchParams.get('labels');
      const state = url.searchParams.get('state') ?? 'open';
      // GitHub's `since` is on the time of the last update, which is the creation unless a seed says otherwise.
      const since = url.searchParams.get('since');
      const chosen = issues.filter((i) => (wanted === null || i.labels.includes(wanted)) && (state === 'all' || i.state === state)
        && (since === null || Date.parse(i.updated_at ?? i.created_at) >= Date.parse(since)));
      const ordered = url.searchParams.get('direction') === 'asc'
        ? [...chosen].sort((a, b) => Date.parse(a.created_at) - Date.parse(b.created_at) || a.number - b.number)
        : [...chosen].reverse();
      response = answer(200, ordered.slice((page - 1) * perPage, page * perPage).map((i) => ({ ...i, labels: i.labels.map((name) => ({ name })) })));
    } else if (kind === 'delete') {
      const index = issues.findIndex((i) => i.node_id === body.variables.id);
      if (emptyDeletes) return answer(200, { data: { deleteIssue: null } });
      if (deleteError) return answer(200, { data: { deleteIssue: null }, errors: [{ type: deleteError, message: 'refused' }] });
      if (index >= 0) issues.splice(index, 1);
      response = answer(200, { data: { deleteIssue: { clientMutationId: null } } });
    }
    if (lose.has(kind)) throw new TypeError('network connection lost');
    return response;
  }
  return {
    fetch,
    calls,
    /** The issues made, oldest first. */
    issues,
    /**
     * Adds an issue that was there before: [createdAt] (ms), [updatedAt] (ms, its last update; the creation
     * when not given), [labels], [body], [state]. Returns its number. Not recorded as a call.
     */
    seed({ createdAt, rawCreatedAt, updatedAt, labels = ['feedback'], body = '', state = 'open', title = 'seeded', pull = false }) {
      const number = nextIssue++;
      issues.push({
        number, title, body, labels, state, node_id: `I_${number}`, created_at: rawCreatedAt ?? new Date(createdAt).toISOString(),
        ...(updatedAt === undefined ? {} : { updated_at: new Date(updatedAt).toISOString() }),
        ...(pull ? { pull_request: {} } : {}),
      });
      return number;
    },
    /** From now on deleteIssue answers 200 with an error of [type] (FORBIDDEN: a token that may not delete). */
    refuseDeletes(type = 'FORBIDDEN') { deleteError = type; },
    /** From now on deleteIssue answers 200 with `data.deleteIssue` null and no errors. */
    emptyDeletes() { emptyDeletes = true; },
    /** The recorded calls of one kind: "issue", "list", "labelled" (by label), "delete", "comment" or "file". */
    of: (kind) => calls.filter((call) => callKind(call) === kind),
    /** From now on calls of [kind] take effect, but their answers never arrive. */
    lose: (kind) => {
      lose.add(kind);
    },
    /** Lets calls of [kind] succeed, and their answers arrive, from now on. */
    heal: (kind) => {
      fail.delete(kind);
      lose.delete(kind);
    },
    /** Makes calls of [kind] wait until release(): for races between requests. */
    hold(kind) {
      held.add(kind);
      gate = new Promise((resolve) => { openGate = resolve; });
    },
    /** Lets the held calls go on. */
    release() {
      held.clear();
      openGate();
    },
  };
}

function callKind({ method, path, query }) {
  if (method === 'POST' && path === '/graphql') return 'delete';
  if (method === 'POST' && /^\/repos\/[^/]+\/[^/]+\/issues$/.test(path)) return 'issue';
  // A look-up by label (the expiry job) is told apart from the look-up by time (filing a message again).
  if (method === 'GET' && /^\/repos\/[^/]+\/[^/]+\/issues$/.test(path)) return query?.has('labels') ? 'labelled' : 'list';
  if (method === 'POST' && /^\/repos\/[^/]+\/[^/]+\/issues\/\d+\/comments$/.test(path)) return 'comment';
  if (method === 'PUT' && /^\/repos\/[^/]+\/[^/]+\/contents\/.+$/.test(path)) return 'file';
  return null;
}

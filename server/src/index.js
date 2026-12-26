import { DurableObject } from 'cloudflare:workers';
import { page, links } from './page.js';

/*
 * The mailbox of Rucksaga parties. It holds sealed letters until every phone has taken them, and knows who
 * may do what. It never sees names, texts, photos or places: they are encrypted on the phones, and the key
 * travels in the part of the link after «#», which browsers do not send to a server.
 *
 * What it does see: random ids of parties and members, sizes, times, network addresses.
 */

const DAY = 24 * 3600 * 1000;
export const LIMIT = {
  members: 200, asks: 50, text: 64 * 1024, card: 8 * 1024, state: 128 * 1024,
  file: 4.2 * 1024 * 1024, part: 1024 * 1024, party: 200 * 1024 * 1024, life: 7 * DAY, idle: 90 * DAY, letters: 200,
};
const ID = /^[A-Za-z0-9_-]{8,64}$/;

const json = (o, status = 200) => new Response(JSON.stringify(o), { status, headers: { 'content-type': 'application/json', 'cache-control': 'no-store' } });
class Refusal extends Error { constructor(status, code) { super(code); this.status = status; this.code = code; } }
const no = (status, code) => { throw new Refusal(status, code); };

export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    if (url.pathname === '/.well-known/assetlinks.json') return json(links);
    if (req.method === 'GET' && (url.pathname === '/' || /^\/o\/[A-Za-z0-9_-]{8,64}\/[A-Za-z0-9_-]{4,64}$/.test(url.pathname))) return page();
    const m = url.pathname.match(/^\/v1\/([A-Za-z0-9_-]{8,64})(\/.*)$/);
    if (!m) return json({ error: 'not_found' }, 404);
    if (Number(req.headers.get('content-length') || 0) > LIMIT.file) return json({ error: 'too_big' }, 413);
    return env.PARTY.get(env.PARTY.idFromName(m[1])).fetch(new Request(new URL(m[2] + url.search, url), req));
  },
};

export class Party extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.ready = false;
  }

  /** Tables appear only when a party is made: a request about an unknown party writes nothing. */
  open(create) {
    if (this.ready) return true;
    const there = this.sql.exec("SELECT count(*) n FROM sqlite_master WHERE type='table' AND name='member'").one().n > 0;
    if (!there && !create) return false;
    if (!there) {
      this.sql.exec(`
        CREATE TABLE meta(k TEXT PRIMARY KEY, v);
        CREATE TABLE member(id TEXT PRIMARY KEY, auth TEXT, role TEXT, pub TEXT, card TEXT, since INTEGER, joined INTEGER, seen INTEGER, gen INTEGER, wrap TEXT);
        CREATE TABLE ask(id TEXT PRIMARY KEY, auth TEXT, pub TEXT, card TEXT, invite TEXT, time INTEGER);
        CREATE TABLE invite(id TEXT PRIMARY KEY, blob TEXT, approve INTEGER, expires INTEGER);
        CREATE TABLE letter(seq INTEGER PRIMARY KEY AUTOINCREMENT, sender TEXT, addressee TEXT, gen INTEGER, time INTEGER, body TEXT);
        CREATE TABLE state(sender TEXT, addressee TEXT, ver INTEGER, gen INTEGER, time INTEGER, body TEXT, PRIMARY KEY(sender, addressee));
        CREATE TABLE file(id TEXT, part INTEGER, owner TEXT, addressee TEXT, time INTEGER, size INTEGER, data BLOB, PRIMARY KEY(id, part));`);
    }
    this.ready = true;
    return true;
  }

  get(k, d = 0) { const r = [...this.sql.exec('SELECT v FROM meta WHERE k=?', k)]; return r.length ? r[0].v : d; }
  set(k, v) { this.sql.exec('INSERT INTO meta VALUES(?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v', k, v); }
  /** One counter for everything that changes, so that a phone asks «what is new since N». */
  tick() { const n = this.get('ver') + 1; this.set('ver', n); return n; }
  row(q, ...a) { return [...this.sql.exec(q, ...a)][0]; }

  async fetch(req) {
    try { return await this.route(req); }
    catch (e) {
      if (e instanceof Refusal) return json({ error: e.code }, e.status);
      console.error(e.stack || String(e));
      return json({ error: 'failed' }, 500);
    }
  }

  async hash(token) {
    const d = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(token));
    return [...new Uint8Array(d)].map(b => b.toString(16).padStart(2, '0')).join('');
  }

  bearer(req) {
    const m = (req.headers.get('authorization') || '').match(/^Bearer ([A-Za-z0-9_-]{8,64})\.([A-Za-z0-9_-]{20,100})$/);
    if (!m) no(401, 'no_key');
    return { id: m[1], token: m[2] };
  }

  async who(req) {
    const { id, token } = this.bearer(req);
    const auth = await this.hash(token);
    const m = this.row('SELECT * FROM member WHERE id=?', id);
    if (!m) no(403, 'not_member');
    if (m.auth !== auth) no(401, 'wrong_key');
    return m;
  }

  async body(req, max) {
    const t = await req.text();
    if (t.length > max) no(413, 'too_big');
    try { const o = JSON.parse(t); if (o && typeof o === 'object') return o; } catch { /* below */ }
    no(400, 'bad_json');
  }

  text(v, max, need = true) {
    if (v == null && !need) return '';
    if (typeof v !== 'string' || v.length > max || (need && !v)) no(400, 'bad_field');
    return v;
  }

  admin(m) { if (m.role !== 'owner' && m.role !== 'admin') no(403, 'not_admin'); }
  owner(m) { if (m.role !== 'owner') no(403, 'not_owner'); }

  async route(req) {
    const url = new URL(req.url);
    const path = url.pathname;
    const now = Date.now();
    const is = (method, p) => req.method === method && path === p;

    if (is('POST', '/new')) {
      const { id, token } = this.bearer(req);
      const o = await this.body(req, LIMIT.card * 2);
      const auth = await this.hash(token);
      const pub = this.text(o.pub, 400), card = this.text(o.card, LIMIT.card);
      const old = this.open(false);
      if (old && this.get('gen')) {
        // The answer to the first try was lost on the way: the same phone asks again
        const me = this.row('SELECT * FROM member WHERE id=?', id);
        if (me && me.auth === auth) return json({ ok: true });
        no(409, 'taken');
      }
      this.open(true);
      this.set('gen', 1); this.set('used', now);
      this.sql.exec("INSERT INTO member VALUES(?,?,'owner',?,?,0,?,?,1,'')", id, auth, pub, card, now, now);
      this.set('people', this.tick());
      await this.ctx.storage.setAlarm(now + DAY);
      return json({ ok: true });
    }

    if (!this.open(false) || !this.get('gen')) no(404, 'no_party');

    // ---------- the link: for those who are not in the party yet ----------
    let m = path.match(/^\/invite\/([A-Za-z0-9_-]{4,64})$/);
    if (m && req.method === 'GET') {
      const i = this.row('SELECT * FROM invite WHERE id=? AND expires>?', m[1], now) || no(410, 'link_off');
      return json({ blob: i.blob, approve: !!i.approve, expires: i.expires, people: this.count() });
    }
    if (m && req.method === 'POST') {
      const { id, token } = this.bearer(req);
      const o = await this.body(req, LIMIT.card * 2);
      const auth = await this.hash(token);
      const pub = this.text(o.pub, 400), card = this.text(o.card, LIMIT.card);
      const me = this.row('SELECT * FROM member WHERE id=?', id);
      if (me) { if (me.auth !== auth) no(401, 'wrong_key'); return json({ joined: true }); }
      const i = this.row('SELECT * FROM invite WHERE id=? AND expires>?', m[1], now) || no(410, 'link_off');
      if (this.count() >= LIMIT.members) no(409, 'full');
      if (i.approve) {
        const was = this.row('SELECT * FROM ask WHERE id=?', id);
        if (was) { if (was.auth !== auth) no(401, 'wrong_key'); return json({ joined: false }); }
        if (this.row('SELECT count(*) n FROM ask').n >= LIMIT.asks) no(409, 'full');
        this.sql.exec('INSERT INTO ask VALUES(?,?,?,?,?,?)', id, auth, pub, card, m[1], now);
        this.set('people', this.tick());
        return json({ joined: false });
      }
      this.enter(id, auth, pub, card, '', now);
      return json({ joined: true });
    }
    if (is('GET', '/asked')) { // «was I let in?»
      const { id, token } = this.bearer(req);
      const auth = await this.hash(token);
      const r = this.row('SELECT auth FROM ask WHERE id=?', id);
      if (r) return r.auth === auth ? json({ joined: false }) : no(401, 'wrong_key');
      const me = this.row('SELECT auth FROM member WHERE id=?', id) || no(410, 'refused');
      return me.auth === auth ? json({ joined: true }) : no(401, 'wrong_key');
    }

    // ---------- members ----------
    const me = await this.who(req);
    if (now - me.seen > 60_000) { this.sql.exec('UPDATE member SET seen=? WHERE id=?', now, me.id); this.set('used', now); }

    if (is('GET', '/sync')) return json(this.sync(me, Number(url.searchParams.get('v')) || 0, Number(url.searchParams.get('s')) || 0));

    if (is('POST', '/letter')) {
      const o = await this.body(req, LIMIT.text + 1000);
      const body = this.text(o.body, LIMIT.text), to = this.text(o.to, 64, false);
      this.fresh(o.gen, to);
      if (to && !this.row('SELECT id FROM member WHERE id=?', to)) no(404, 'no_member');
      this.sql.exec('INSERT INTO letter(sender,addressee,gen,time,body) VALUES(?,?,?,?,?)', me.id, to, this.get('gen'), now, body);
      return json({ seq: this.row('SELECT last_insert_rowid() n').n });
    }

    if (is('PUT', '/state')) {
      const o = await this.body(req, LIMIT.state + 1000);
      const body = this.text(o.body, LIMIT.state), to = this.text(o.to, 64, false);
      this.fresh(o.gen, to);
      if (to && !this.row('SELECT id FROM member WHERE id=?', to)) no(404, 'no_member');
      this.sql.exec(`INSERT INTO state VALUES(?,?,?,?,?,?) ON CONFLICT(sender,addressee)
        DO UPDATE SET ver=excluded.ver, gen=excluded.gen, time=excluded.time, body=excluded.body`, me.id, to, this.tick(), this.get('gen'), now, body);
      return json({ ok: true });
    }

    if (is('PUT', '/card')) {
      const o = await this.body(req, LIMIT.card + 1000);
      this.sql.exec('UPDATE member SET card=? WHERE id=?', this.text(o.card, LIMIT.card), me.id);
      this.set('people', this.tick());
      return json({ ok: true });
    }

    m = path.match(/^\/file\/([A-Za-z0-9_-]{8,64})$/);
    if (m && req.method === 'PUT') return this.keep(req, m[1], me, url.searchParams.get('to') || '', now);
    if (m && req.method === 'GET') {
      const parts = [...this.sql.exec('SELECT owner,addressee,time,data FROM file WHERE id=? ORDER BY part', m[1])];
      const f = parts[0];
      // What was sent before this person came is not for them, like the letters
      if (!f || (f.addressee && f.addressee !== me.id && f.owner !== me.id) || (f.owner !== me.id && f.time < me.joined)) no(404, 'no_file');
      return new Response(new Blob(parts.map(p => p.data)), { headers: { 'content-type': 'application/octet-stream', 'cache-control': 'no-store' } });
    }

    if (is('POST', '/leave')) {
      if (me.role === 'owner' && this.count() > 1) {
        const o = await this.body(req, 1000);
        // The owner names the next one; without a name it is the admin who has been here longest, then the oldest member
        const next = o.next ? this.row('SELECT id FROM member WHERE id=? AND id<>?', o.next, me.id) || no(404, 'no_member')
          : this.row("SELECT id FROM member WHERE id<>? ORDER BY role='admin' DESC, joined LIMIT 1", me.id);
        this.sql.exec("UPDATE member SET role='owner' WHERE id=?", next.id);
      }
      this.out(me.id);
      if (!this.count()) await this.wipe();
      return json({ ok: true });
    }

    // ---------- admins ----------
    if (is('GET', '/invites')) { this.admin(me); return json({ invites: [...this.sql.exec('SELECT id,approve,expires FROM invite WHERE expires>?', now)] }); }
    if (is('POST', '/invites')) {
      this.admin(me);
      const o = await this.body(req, LIMIT.card + 1000);
      if (!/^[A-Za-z0-9_-]{4,64}$/.test(o.id || '')) no(400, 'bad_field');
      const days = Math.min(Math.max(Number(o.days) || 7, 1), 30);
      this.sql.exec('DELETE FROM invite'); // one link at a time: a new one switches the old one off
      this.sql.exec('INSERT INTO invite VALUES(?,?,?,?)', o.id, this.text(o.blob, LIMIT.card), o.approve ? 1 : 0, now + days * DAY);
      this.set('people', this.tick());
      return json({ expires: now + days * DAY });
    }
    m = path.match(/^\/invites\/([A-Za-z0-9_-]{4,64})$/);
    if (m && req.method === 'DELETE') {
      this.admin(me);
      this.sql.exec('DELETE FROM invite WHERE id=?', m[1]);
      this.set('people', this.tick());
      return json({ ok: true });
    }
    if (is('POST', '/answer')) {
      this.admin(me);
      const o = await this.body(req, LIMIT.card);
      const a = this.row('SELECT * FROM ask WHERE id=?', String(o.id || '')) || no(404, 'no_ask');
      if (o.yes) {
        const wrap = this.text(o.wrap, 1000);
        this.fresh(o.gen, '');
        if (this.count() >= LIMIT.members) no(409, 'full');
        this.sql.exec('DELETE FROM ask WHERE id=?', a.id);
        this.enter(a.id, a.auth, a.pub, this.text(o.card, LIMIT.card), wrap, now);
      } else {
        this.sql.exec('DELETE FROM ask WHERE id=?', a.id);
        this.set('people', this.tick());
      }
      return json({ ok: true });
    }
    if (is('POST', '/role')) {
      this.owner(me);
      const o = await this.body(req, 1000);
      const t = this.row('SELECT * FROM member WHERE id=?', String(o.id || '')) || no(404, 'no_member');
      if (t.id === me.id || !['owner', 'admin', 'member'].includes(o.role)) no(400, 'bad_field');
      if (o.role === 'owner') this.sql.exec("UPDATE member SET role='admin' WHERE id=?", me.id); // one owner at a time
      this.sql.exec('UPDATE member SET role=? WHERE id=?', o.role, t.id);
      this.set('people', this.tick());
      return json({ ok: true });
    }
    if (is('POST', '/remove')) {
      this.admin(me);
      const o = await this.body(req, LIMIT.members * 1200);
      const t = this.row('SELECT * FROM member WHERE id=?', String(o.id || '')) || no(404, 'no_member');
      if (t.id === me.id || t.role === 'owner' || (t.role === 'admin' && me.role !== 'owner')) no(403, 'not_allowed');
      // The new key comes sealed for everyone who stays, together with the removal: there is no moment without it
      this.rekey(o, t.id);
      this.out(t.id);
      return json({ gen: this.get('gen') });
    }
    if (is('POST', '/rekey')) { // somebody has left by themselves: they still hold the key
      this.admin(me);
      this.rekey(await this.body(req, LIMIT.members * 1200), '');
      return json({ gen: this.get('gen') });
    }
    no(404, 'not_found');
  }

  count() { return this.row('SELECT count(*) n FROM member').n; }

  /** A letter for all sealed with an old key would be readable by somebody who has been removed. */
  fresh(gen, to) { if (!to && Number(gen) !== this.get('gen')) no(409, 'old_key'); }

  enter(id, auth, pub, card, wrap, now) {
    const seq = this.row('SELECT coalesce(max(seq),0) n FROM letter').n;
    this.sql.exec("INSERT INTO member VALUES(?,?,'member',?,?,?,?,?,?,?)", id, auth, pub, card, seq, now, now, this.get('gen'), wrap);
    this.set('people', this.tick());
  }

  rekey(o, without) {
    if (Number(o.gen) !== this.get('gen') + 1) no(409, 'old_key');
    const stay = [...this.sql.exec('SELECT id FROM member WHERE id<>?', without)].map(r => r.id);
    const wraps = o.wraps && typeof o.wraps === 'object' ? o.wraps : {};
    for (const id of stay) if (typeof wraps[id] !== 'string' || !wraps[id] || wraps[id].length > 1000) no(409, 'people_changed');
    const cards = o.cards && typeof o.cards === 'object' ? o.cards : {};
    for (const id of stay) {
      this.sql.exec('UPDATE member SET gen=?, wrap=? WHERE id=?', o.gen, wraps[id], id);
      if (typeof cards[id] === 'string' && cards[id].length <= LIMIT.card) this.sql.exec('UPDATE member SET card=? WHERE id=?', cards[id], id);
    }
    this.sql.exec('DELETE FROM invite'); // the link carries the old key
    this.set('gen', Number(o.gen));
    this.set('people', this.tick());
  }

  out(id) {
    this.sql.exec('DELETE FROM member WHERE id=?', id);
    this.sql.exec('DELETE FROM state WHERE sender=? OR addressee=?', id, id);
    this.sql.exec('DELETE FROM letter WHERE addressee=?', id);
    this.set('people', this.tick());
  }

  sync(me, v, s) {
    const ver = this.get('ver'), people = this.get('people');
    const from = Math.max(s, me.since);
    const letters = [...this.sql.exec("SELECT seq,sender,addressee,gen,time,body FROM letter WHERE seq>? AND (addressee='' OR addressee=? OR sender=?) ORDER BY seq LIMIT ?", from, me.id, me.id, LIMIT.letters)]
      .map(l => ({ seq: l.seq, from: l.sender, to: l.addressee, gen: l.gen, time: l.time, body: l.body }));
    const o = { v: ver, letters, more: letters.length === LIMIT.letters, now: Date.now() };
    o.s = letters.length ? letters[letters.length - 1].seq : from;
    if (v < ver) o.states = [...this.sql.exec("SELECT sender,addressee,gen,time,body FROM state WHERE ver>? AND sender<>? AND (addressee='' OR addressee=?)", v, me.id, me.id)]
      .map(l => ({ from: l.sender, to: l.addressee, gen: l.gen, time: l.time, body: l.body }));
    if (v < people) {
      const mine = this.row('SELECT role,gen,wrap FROM member WHERE id=?', me.id);
      o.gen = this.get('gen');
      o.role = mine.role; o.wrap = mine.wrap;
      o.people = [...this.sql.exec('SELECT id,role,pub,card,joined FROM member ORDER BY joined')];
      if (me.role !== 'member') {
        o.asks = [...this.sql.exec('SELECT id,pub,card,time FROM ask ORDER BY time')];
        o.invite = this.row('SELECT id,approve,expires FROM invite WHERE expires>?', Date.now()) || null;
      }
    }
    return o;
  }

  async keep(req, id, me, to, now) {
    const buf = new Uint8Array(await req.arrayBuffer());
    if (!buf.length || buf.length > LIMIT.file) no(413, 'too_big');
    const was = this.row('SELECT owner FROM file WHERE id=?', id);
    if (was) { if (was.owner !== me.id) no(409, 'taken'); return json({ ok: true }); }
    if (this.row('SELECT coalesce(sum(size),0) n FROM file').n + buf.length > LIMIT.party) no(507, 'no_room');
    this.ctx.storage.transactionSync(() => {
      for (let p = 0; p * LIMIT.part < buf.length; p++) {
        const d = buf.slice(p * LIMIT.part, (p + 1) * LIMIT.part);
        this.sql.exec('INSERT INTO file VALUES(?,?,?,?,?,?,?)', id, p, me.id, to, now, d.length, d.buffer);
      }
    });
    return json({ ok: true });
  }

  async wipe() { await this.ctx.storage.deleteAlarm(); await this.ctx.storage.deleteAll(); this.ready = false; }

  /** Once a day: what is older than a week goes, and a party nobody has opened for three months goes whole. */
  async alarm() {
    if (!this.open(false)) return;
    const now = Date.now();
    if (now - this.get('used') > LIMIT.idle) return this.wipe();
    this.sql.exec('DELETE FROM letter WHERE time<?', now - LIMIT.life);
    this.sql.exec('DELETE FROM file WHERE time<?', now - LIMIT.life);
    this.sql.exec('DELETE FROM ask WHERE time<?', now - LIMIT.life);
    this.sql.exec('DELETE FROM invite WHERE expires<?', now);
    await this.ctx.storage.setAlarm(now + DAY);
  }
}

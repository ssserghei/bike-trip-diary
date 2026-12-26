// Runs against a local mailbox (npm run dev) or the address in MAILBOX.
import assert from 'node:assert/strict';
const B = process.env.MAILBOX || 'http://127.0.0.1:8787';
const rnd = n => Buffer.from(crypto.getRandomValues(new Uint8Array(n))).toString('base64url');
const P = rnd(12);
const who = n => ({ id: n + rnd(9), t: rnd(32) });
const call = async (u, method, path, body, raw) => {
  const r = await fetch(`${B}/v1/${P}${path}`, { method, headers: u ? { authorization: `Bearer ${u.id}.${u.t}` } : {}, body: raw ? body : body && JSON.stringify(body) });
  const buf = Buffer.from(await r.arrayBuffer());
  let o = buf; try { o = JSON.parse(buf); } catch { /* bytes */ }
  return { s: r.status, o, buf };
};
const ok = async (...a) => { const r = await call(...a); assert.equal(r.s, 200, `${a[1]} ${a[2]}: ${r.s} ${r.buf.toString().slice(0, 100)}`); return r.o; };
const bad = async (st, code, ...a) => { const r = await call(...a); assert.deepEqual([r.s, r.o.error], [st, code], `${a[1]} ${a[2]}`); };
const card = n => ({ pub: 'pub-' + n, card: 'card-' + n });

const ana = who('a'), geo = who('g'), ion = who('i'), eve = who('e'), len = who('l');
await bad(404, 'no_party', ana, 'GET', '/sync');
await ok(ana, 'POST', '/new', card('ana'));
await ok(ana, 'POST', '/new', card('ana')); // a repeated try of the same phone
await bad(409, 'taken', eve, 'POST', '/new', card('eve'));
await ok(ana, 'POST', '/letter', { gen: 1, body: 'before' });

// the link
await bad(410, 'link_off', geo, 'POST', '/invite/none', card('geo'));
await ok(ana, 'POST', '/invites', { id: 'link1', blob: 'sealed', days: 7 });
assert.equal((await ok(null, 'GET', '/invite/link1')).blob, 'sealed');
assert.deepEqual(await ok(geo, 'POST', '/invite/link1', card('geo')), { joined: true });
assert.deepEqual(await ok(geo, 'POST', '/invite/link1', card('geo')), { joined: true });
await bad(403, 'not_admin', geo, 'POST', '/invites', { id: 'mine1', blob: 'x' });

// the newcomer sees nothing said before; then letters, private ones only for the two
let g = await ok(geo, 'GET', '/sync?v=0&s=0');
assert.equal(g.letters.length, 0); assert.equal(g.people.length, 2); assert.equal(g.role, 'member'); assert.equal(g.asks, undefined);
await ok(ion, 'POST', '/invite/link1', card('ion'));
await ok(ana, 'POST', '/letter', { gen: 1, body: 'to all' });
await ok(ana, 'POST', '/letter', { gen: 1, to: geo.id, body: 'secret' });
g = await ok(geo, 'GET', `/sync?v=${g.v}&s=${g.s}`);
assert.deepEqual(g.letters.map(l => l.body), ['to all', 'secret']); assert.equal(g.people.length, 3);
assert.deepEqual((await ok(ion, 'GET', '/sync')).letters.map(l => l.body), ['to all']);
const again = await ok(geo, 'GET', `/sync?v=${g.v}&s=${g.s}`);
assert.equal(again.letters.length, 0); assert.equal(again.people, undefined); assert.equal(again.states, undefined);

// states: one slot, the last word stands
await ok(geo, 'PUT', '/state', { gen: 1, body: 'here' }); await ok(geo, 'PUT', '/state', { gen: 1, body: 'there' });
await ok(geo, 'PUT', '/state', { gen: 1, to: ana.id, body: 'my bag' });
assert.deepEqual((await ok(ion, 'GET', '/sync')).states.map(x => x.body), ['there']);
assert.deepEqual((await ok(ana, 'GET', '/sync')).states.map(x => x.body).sort(), ['my bag', 'there']);

// files, bigger than one part
const file = crypto.getRandomValues(new Uint8Array(65536)); const big = Buffer.concat(Array(40).fill(Buffer.from(file)));
await ok(ana, 'PUT', '/file/photo00001', big, true);
assert.ok((await call(geo, 'GET', '/file/photo00001')).buf.equals(big));
await ok(ana, 'PUT', '/file/photo00002?to=' + geo.id, Buffer.from('for geo'), true);
await bad(404, 'no_file', ion, 'GET', '/file/photo00002'); await bad(409, 'taken', ion, 'PUT', '/file/photo00001', big, true);
await bad(413, 'too_big', ana, 'PUT', '/file/photo00003', Buffer.alloc(5e6), true);

// roles
await bad(403, 'not_owner', geo, 'POST', '/role', { id: ion.id, role: 'admin' });
await ok(ana, 'POST', '/role', { id: geo.id, role: 'admin' });
await bad(403, 'not_allowed', geo, 'POST', '/remove', { id: ana.id, gen: 2, wraps: {} });

// a link with consent: asking gives nothing yet
await ok(geo, 'POST', '/invites', { id: 'link2', blob: 'sealed2', approve: true });
await bad(410, 'link_off', eve, 'POST', '/invite/link1', card('eve'));
assert.deepEqual(await ok(len, 'POST', '/invite/link2', card('len')), { joined: false });
await ok(eve, 'POST', '/invite/link2', card('eve'));
await bad(403, 'not_member', len, 'GET', '/sync');
assert.equal((await ok(geo, 'GET', '/sync')).asks.length, 2);
await ok(geo, 'POST', '/answer', { id: len.id, yes: true, gen: 1, wrap: 'key for len', card: 'card-len' });
await ok(geo, 'POST', '/answer', { id: eve.id, yes: false });
assert.deepEqual(await ok(len, 'GET', '/asked'), { joined: true }); await bad(410, 'refused', eve, 'GET', '/asked');
assert.equal((await ok(len, 'GET', '/sync')).wrap, 'key for len');
await bad(404, 'no_file', len, 'GET', '/file/photo00001'); // sent before Len came

// removal: a new key for those who stay, the old link is dead, the old key is refused
await bad(409, 'people_changed', geo, 'POST', '/remove', { id: ion.id, gen: 2, wraps: { [ana.id]: 'a' } });
await ok(geo, 'POST', '/remove', { id: ion.id, gen: 2, wraps: { [ana.id]: 'ka', [geo.id]: 'kg', [len.id]: 'kl' } });
await bad(403, 'not_member', ion, 'GET', '/sync'); await bad(410, 'link_off', ion, 'POST', '/invite/link2', card('ion'));
await bad(409, 'old_key', ana, 'POST', '/letter', { gen: 1, body: 'late' });
await ok(ana, 'POST', '/letter', { gen: 2, body: 'without ion' });
assert.equal((await ok(ana, 'GET', '/sync')).wrap, 'ka');

// somebody else's name with another key
await bad(401, 'wrong_key', { id: ana.id, t: rnd(32) }, 'GET', '/sync'); await bad(401, 'no_key', null, 'GET', '/sync');
// the owner leaves: the admin takes over; the last one closes the door
await ok(ana, 'POST', '/leave', {});
assert.equal((await ok(geo, 'GET', '/sync')).role, 'owner');
await ok(geo, 'POST', '/role', { id: len.id, role: 'owner' });
g = await ok(geo, 'GET', '/sync'); assert.equal(g.role, 'admin'); assert.equal(g.people.filter(p => p.role === 'owner').length, 1);
await ok(geo, 'POST', '/leave', {}); await ok(len, 'POST', '/leave', {});
await bad(404, 'no_party', len, 'GET', '/sync');

const l = await (await fetch(B + '/.well-known/assetlinks.json')).json(); assert.equal(l[0].target.package_name, 'md.serghei.tripdiary');
const h = await (await fetch(`${B}/o/${P}/link1`)).text(); assert.ok(h.includes('Вступить в отряд'));
console.log('mailbox: all checks passed');

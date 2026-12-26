// Companions for the emulator check: they speak to the local mailbox the way the app does.
// node friends.mjs make | say | state | owner | ask <link> | file
import fs from 'node:fs';
const B = 'http://127.0.0.1:8787', S = '/tmp/friends.json';
const s = crypto.subtle, te = new TextEncoder(), rnd = n => crypto.getRandomValues(new Uint8Array(n));
const enc = b => Buffer.from(b).toString('base64url'), dec = t => new Uint8Array(Buffer.from(t, 'base64url'));
const sha = async b => new Uint8Array(await s.digest('SHA-256', b));
const seal = async (k, o) => { const iv = rnd(12); const c = await s.encrypt({ name: 'AES-GCM', iv }, await s.importKey('raw', k, 'AES-GCM', false, ['encrypt']), te.encode(JSON.stringify(o))); return enc(Buffer.concat([iv, Buffer.from(c)])); };
const unseal = async (k, t) => { const d = dec(t); return JSON.parse(Buffer.from(await s.decrypt({ name: 'AES-GCM', iv: d.slice(0, 12) }, await s.importKey('raw', k, 'AES-GCM', false, ['decrypt']), d.slice(12))).toString()); };
const person = async (n, a) => { const k = await s.generateKey({ name: 'ECDH', namedCurve: 'P-256' }, true, ['deriveBits']); return { id: Buffer.from(rnd(8)).toString('hex'), t: enc(rnd(32)), n, a, pub: enc(await s.exportKey('spki', k.publicKey)) }; };
const card = p => ({ n: p.n, a: p.a, p: p.id, pub: p.pub });
const call = async (party, p, method, path, body) => { const r = await fetch(`${B}/v1/${party}${path}`, { method, headers: { authorization: `Bearer ${p.id}.${p.t}` }, body: body && JSON.stringify(body) }); const t = await r.text(); if (!r.ok) throw Error(`${method} ${path} ${r.status} ${t}`); return JSON.parse(t); };
const st = fs.existsSync(S) ? JSON.parse(fs.readFileSync(S)) : null; const save = o => fs.writeFileSync(S, JSON.stringify(o));
const cmd = process.argv[2];
const make = async (name, list) => {
  const party = enc(rnd(12)), key = enc(rnd(32)), lk = enc(rnd(16)), who = [];
  for (const [n, a] of list) who.push(await person(n, a));
  await call(party, who[0], 'POST', '/new', { pub: who[0].pub, card: await seal(dec(key), card(who[0])) });
  await call(party, who[0], 'POST', '/invites', { id: 'invite01', days: 7, approve: false, blob: await seal(await sha(dec(lk)), { n: name, by: `${who[0].a} ${who[0].n}`, g: 1, k: key }), note: await seal(dec(key), { k: lk }) });
  for (const p of who.slice(1)) await call(party, p, 'POST', '/invite/invite01', { pub: p.pub, card: await seal(dec(key), card(p)) });
  return { party, key, who, url: `http://10.0.2.2:8787/o/${party}/invite01#${lk}` };
};
if (cmd === 'make') {
  const a = await make('Днестр, май', [['Лена', '🦊'], ['Дима', '🐻'], ['Оля', '🦉']]);
  const b = await make('Карпаты', [['Андрей', '🐺']]);
  save({ ...a, other: b.url }); console.log(a.url);
} else if (cmd === 'other') console.log(st.other);
else if (cmd === 'say') {
  const now = Date.now(); let i = 0;
  for (const [w, t] of [[0, 'Всем привет! Сбор в субботу в 7:30 у моста'], [1, 'Буду. Котелок и горелку беру я'], [2, 'А я палатку на троих 🏕']])
    await call(st.party, st.who[w], 'POST', '/letter', { gen: 1, body: await seal(dec(st.key), { id: 'msg' + enc(rnd(9)), from: st.who[w].id, fromName: st.who[w].n, to: '', text: t, time: now - 3000 + 1000 * i++ }) });
} else if (cmd === 'state') { // Лена has read everything and shows her place
  const now = Date.now();
  await call(st.party, st.who[0], 'PUT', '/state', { gen: 1, body: await seal(dec(st.key), { t: now, loc: 'on', lat: 47.204, lon: 28.866, lt: now, g: 'Днестр, май', gt: 5 }) });
} else if (cmd === 'read') { // what the phone wrote, as Лена sees it
  const r = await call(st.party, st.who[0], 'GET', '/sync?v=0&s=0');
  for (const p of r.people) console.log('@@F person', p.role, (await unseal(dec(st.key), p.card)).n);
  for (const l of r.letters) if (!l.to) console.log('@@F letter', JSON.stringify((await unseal(dec(st.key), l.body)).text));
} else if (cmd === 'owner') {
  const r = await call(st.party, st.who[0], 'GET', '/sync?v=0&s=0');
  const me = r.people.find(p => !st.who.some(w => w.id === p.id));
  await call(st.party, st.who[0], 'POST', '/role', { id: me.id, role: 'owner' });
} else if (cmd === 'ask') { // a stranger taps the link with consent
  const m = process.argv[3].match(/\/o\/([^/]+)\/([^#]+)#(.+)$/); const p = await person('Игорь', '🐸');
  console.log('@@F ask', JSON.stringify(await call(m[1], p, 'POST', `/invite/${m[2]}`, { pub: p.pub, card: await seal(await sha(dec(m[3])), card(p)) })));
  save({ ...st, igor: p, asked: m[1] });
} else if (cmd === 'asked') console.log('@@F asked', JSON.stringify(await call(st.asked, st.igor, 'GET', '/asked')));

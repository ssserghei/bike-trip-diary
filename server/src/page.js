/** Android opens links of this address in Rucksaga by itself: this names the app and the key it is signed with. */
export const links = [{
  relation: ['delegate_permission/common.handle_all_urls'],
  target: { namespace: 'android_app', package_name: 'md.serghei.tripdiary', sha256_cert_fingerprints: ['D8:B1:A1:63:1E:22:A3:F9:7F:66:39:18:87:74:F3:43:CB:A2:F6:00:D2:58:E0:42:F8:69:23:8A:8F:4D:92:22'] },
}];

/** The public download page: the app's own repository is closed. A new build has to be put there too. */
const APK = 'https://ssserghei.github.io/velo-live/app/';

/** The page of a link for a phone without Rucksaga. The party's name is opened here, in the browser, with the key after «#». */
const html = `<!doctype html><html lang="ru"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Приглашение в отряд · Rucksaga</title>
<meta property="og:title" content="🏕 Приглашение в отряд"><meta property="og:description" content="Отряд в Rucksaga. Нажми, чтобы вступить.">
<meta name="robots" content="noindex"><meta name="referrer" content="no-referrer">
<style>
:root{--bg:#FFFCF5;--ink:#1C1B17;--mut:#4B473E;--p:#2E5139;--sc:#F1E4C8}
@media(prefers-color-scheme:dark){:root{--bg:#1B1A16;--ink:#F3ECDD;--mut:#CFC7B5;--p:#4F8A63;--sc:#3A3427}}
body{margin:0;background:var(--bg);color:var(--ink);font:17px/1.45 system-ui,Roboto,sans-serif}
main{max-width:26rem;margin:0 auto;padding:36px 20px;text-align:center}
.face{width:88px;height:88px;border-radius:50%;background:var(--sc);font-size:48px;line-height:88px;margin:0 auto 14px}
h1{font-size:25px;line-height:1.2;margin:0 0 4px;overflow-wrap:anywhere}.m{color:var(--mut);font-size:15px}
a.b{display:block;border-radius:28px;padding:15px;margin:14px 0 0;font-weight:700;text-decoration:none;background:var(--p);color:#fff}
a.b.l{background:none;border:2px solid var(--p);color:var(--ink)}
</style></head><body><main>
<div class="face">🏕</div><h1 id="n">Приглашение в отряд</h1><p class="m" id="s">Rucksaga: дневник похода, карта и чат отряда</p>
<div id="go"><a class="b" id="open" href="#">Вступить в отряд</a><a class="b l" href="${APK}">Скачать Rucksaga</a>
<p class="m">Если Rucksaga ещё не стоит, сначала скачай её, потом вернись сюда и нажми «Вступить». Телефон спросит разрешение на установку: это обычный вопрос для приложений не из Google Play.</p>
<p class="m">Нужен Android 10 или новее. Для iPhone приложения пока нет.</p></div>
</main><script>
(async () => {
  const $ = id => document.getElementById(id);
  const m = location.pathname.match(/^\\/o\\/([\\w-]+)\\/([\\w-]+)$/);
  if (!m) { $('open').remove(); return; }
  $('open').href = 'intent://' + location.host + location.pathname + '?k=' + encodeURIComponent(location.hash.slice(1)) + '#Intent;scheme=https;package=md.serghei.tripdiary;end';
  try {
    const r = await fetch('/v1/' + m[1] + '/invite/' + m[2]);
    if (r.status === 410 || r.status === 404) { $('n').textContent = 'Ссылка больше не действует'; $('s').textContent = 'Попроси новую у того, кто её прислал.'; $('open').remove(); return; }
    const o = await r.json();
    const b64 = t => Uint8Array.from(atob(t.replace(/-/g, '+').replace(/_/g, '/')), c => c.charCodeAt(0));
    const d = b64(o.blob), key = await crypto.subtle.importKey('raw', await crypto.subtle.digest('SHA-256', b64(location.hash.slice(1))), 'AES-GCM', false, ['decrypt']);
    const c = JSON.parse(new TextDecoder().decode(await crypto.subtle.decrypt({ name: 'AES-GCM', iv: d.slice(0, 12) }, key, d.slice(12))));
    if (c.n) $('n').textContent = c.n;
    $('s').textContent = 'людей: ' + o.people + (c.by ? ' · зовёт ' + c.by : '');
    if (o.approve) $('open').textContent = 'Попроситься в отряд';
  } catch (e) { /* the name stays unknown, the buttons work */ }
})();
</script></body></html>`;

export const page = () => new Response(html, { headers: {
  'content-type': 'text/html; charset=utf-8', 'cache-control': 'public, max-age=300', 'referrer-policy': 'no-referrer',
  'content-security-policy': "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; frame-ancestors 'none'",
} });

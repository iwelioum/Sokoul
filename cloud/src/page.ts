// The page a phone opens from the TV's QR code: type or check the code, confirm, done. Monochrome, as the apps.

function escape(text: string): string {
  return text.replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]!));
}

export function linkPage(code: string): Response {
  const value = escape(code.toUpperCase().replace(/[^A-Z0-9-]/g, '').slice(0, 9));
  const html = `<!doctype html>
<html lang="fr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>Sokoul — Connecter un appareil</title>
<style>
  :root { color-scheme: dark; }
  body { margin: 0; min-height: 100vh; display: grid; place-items: center; background: #000; color: #f5f5f7;
    font: 17px/1.4 -apple-system, "SF Pro Text", Inter, system-ui, sans-serif; padding: 0 16px; }
  main { width: 100%; max-width: 420px; }
  h1 { font-size: 29px; margin: 0 0 8px; }
  p { color: rgba(245,245,247,.6); margin: 0 0 24px; }
  input { width: 100%; box-sizing: border-box; font: 600 25px/1 ui-monospace, monospace; letter-spacing: .12em;
    text-align: center; padding: 16px; border-radius: 14px; border: 1px solid rgba(255,255,255,.2); background: #111; color: #fff; }
  button { margin-top: 16px; width: 100%; padding: 16px; border: 0; border-radius: 14px; background: #f5f5f7; color: #000;
    font-family: inherit; font-size: 17px; font-weight: 600; line-height: 1; cursor: pointer; }
  button:disabled { opacity: .5; }
  #status { margin-top: 16px; min-height: 1.4em; color: #f5f5f7; }
</style></head>
<body><main>
  <h1>Connecter un appareil</h1>
  <p>Saisissez le code affiché sur la TV ou la tablette. Elle sera connectée à votre compte Sokoul.</p>
  <form id="f"><input id="code" name="code" autocomplete="off" autocapitalize="characters" maxlength="9" value="${value}" aria-label="Code">
  <button id="go" type="submit">Connecter</button></form>
  <p id="status" role="status"></p>
</main>
<script>
  const f = document.getElementById('f'), go = document.getElementById('go'), status = document.getElementById('status');
  f.addEventListener('submit', async (e) => {
    e.preventDefault();
    go.disabled = true; status.textContent = '';
    try {
      const r = await fetch('/web/link/confirm', { method: 'POST', headers: { 'content-type': 'application/json' },
        body: JSON.stringify({ userCode: document.getElementById('code').value }) });
      const body = await r.json().catch(() => ({}));
      if (r.ok) { status.textContent = '« ' + body.deviceName + ' » est connecté. Vous pouvez fermer cette page.'; return; }
      status.textContent = body.error === 'invalid_code' ? 'Ce code ne fonctionne pas ou a expiré. Affichez-en un nouveau sur l’appareil.'
        : body.error === 'not_invited' ? 'Cette adresse e-mail n’est pas invitée sur ce Sokoul.'
        : 'La connexion n’a pas abouti. Réessayez.';
    } catch { status.textContent = 'Pas de réponse. Vérifiez la connexion et réessayez.'; }
    go.disabled = false;
  });
</script></body></html>`;
  return new Response(html, {
    headers: {
      'content-type': 'text/html; charset=utf-8', 'cache-control': 'no-store',
      'content-security-policy': "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'; form-action 'self'; frame-ancestors 'none'",
      'referrer-policy': 'no-referrer', 'x-content-type-options': 'nosniff',
    },
  });
}

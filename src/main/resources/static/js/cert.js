/*
 * 행정누리 로그인 인증서 (브라우저 WebCrypto)
 * - 등록: ECDSA P-256 열쇠 쌍을 만들고, 개인키를 인증서 비밀번호(PBKDF2-SHA256 → AES-GCM)로 암호화해 파일로 내려받는다.
 *   서버에는 공개키(x, y)와 일련번호, 새 개인키로 한 서명만 보낸다. 인증서 비밀번호는 서버로 가지 않는다.
 * - 확인: 인증서 파일(또는 이 브라우저에 저장한 것)을 인증서 비밀번호로 풀어 서버가 준 1회용 값에 서명한다.
 */
(function () {
  'use strict';
  var root = document.getElementById('cert-app');
  if (!root) return;
  var mode = root.getAttribute('data-mode');
  var loginId = root.getAttribute('data-login');
  var challenge = root.getAttribute('data-challenge');
  var form = root.querySelector('form');
  var msg = document.getElementById('cert-msg');
  var STORE = 'hjn-cert:' + loginId;
  var ITER = 310000;
  var enc = new TextEncoder();

  function show(text, ok) {
    msg.textContent = text;
    msg.className = 'alert ' + (ok ? 'alert-success' : 'alert-error');
    msg.hidden = false;
  }
  function b64u(buf) {
    var s = '', b = new Uint8Array(buf);
    for (var i = 0; i < b.length; i++) s += String.fromCharCode(b[i]);
    return btoa(s).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
  }
  function unb64u(s) {
    s = s.replace(/-/g, '+').replace(/_/g, '/');
    while (s.length % 4) s += '=';
    var bin = atob(s), out = new Uint8Array(bin.length);
    for (var i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    return out;
  }
  function hex(buf) {
    return Array.prototype.map.call(new Uint8Array(buf), function (x) { return ('0' + x.toString(16)).slice(-2); }).join('');
  }
  function message(m, extra) {
    return 'HJN-CERT|' + m + '|' + loginId + '|' + challenge + (extra ? '|' + extra : '');
  }
  function kek(password, salt, iter) {
    return crypto.subtle.importKey('raw', enc.encode(password), 'PBKDF2', false, ['deriveKey']).then(function (base) {
      return crypto.subtle.deriveKey({ name: 'PBKDF2', salt: salt, iterations: iter, hash: 'SHA-256' }, base,
        { name: 'AES-GCM', length: 256 }, false, ['encrypt', 'decrypt']);
    });
  }
  function post(url, data) {
    var fd = new FormData();
    var token = form.querySelector('input[name="_csrf"]');
    if (token) fd.append('_csrf', token.value);
    Object.keys(data).forEach(function (k) { fd.append(k, data[k]); });
    return fetch(url, { method: 'POST', body: fd, credentials: 'same-origin' }).then(function (r) {
      if (!r.ok) throw new Error('서버 응답 ' + r.status);
      return r.json();
    });
  }
  function busy(on) {
    form.querySelectorAll('button').forEach(function (b) { b.disabled = on; });
  }

  if (!window.crypto || !crypto.subtle) {
    show('이 화면은 보안 연결(https)에서만 인증서를 쓸 수 있습니다. 주소가 https:// 로 시작하는지 확인하세요.', false);
    busy(true);
    return;
  }

  /* ------------------------------------------------------------ 확인 (열흘마다) */
  if (mode === 'verify') {
    var saved = null;
    try { saved = localStorage.getItem(STORE); } catch (e) { saved = null; }
    var savedBox = document.getElementById('cert-saved');
    if (saved && savedBox) savedBox.hidden = false;
    form.addEventListener('submit', function (ev) {
      ev.preventDefault();
      var pw = form.querySelector('[name="certPassword"]').value;
      var file = form.querySelector('[name="certFile"]').files[0];
      var useSaved = form.querySelector('[name="useSaved"]');
      var textP = file ? file.text() : (saved && useSaved && useSaved.checked ? Promise.resolve(saved) : null);
      if (!textP) { show('인증서 파일을 고르세요.', false); return; }
      busy(true);
      var cert;
      textP.then(function (t) {
        cert = JSON.parse(t);
        if (cert.format !== 'HJN-CERT') throw new Error('행정누리 인증서 파일이 아닙니다.');
        if (cert.loginId !== loginId) throw new Error('다른 사람(' + cert.loginId + ')의 인증서입니다.');
        return kek(pw, unb64u(cert.kdf.salt), cert.kdf.iterations);
      }).then(function (key) {
        return crypto.subtle.decrypt({ name: 'AES-GCM', iv: unb64u(cert.enc.iv) }, key, unb64u(cert.privateKey))
          .catch(function () { throw new Error('인증서 비밀번호가 맞지 않습니다.'); });
      }).then(function (pkcs8) {
        return crypto.subtle.importKey('pkcs8', pkcs8, { name: 'ECDSA', namedCurve: 'P-256' }, false, ['sign']);
      }).then(function (priv) {
        return crypto.subtle.sign({ name: 'ECDSA', hash: 'SHA-256' }, priv, enc.encode(message('verify')));
      }).then(function (sig) {
        return post(root.getAttribute('data-verify'), { signature: b64u(sig) });
      }).then(function (r) {
        if (r.ok) { show('확인했습니다.', true); location.href = r.next; return; }
        if (r.challenge) { challenge = r.challenge; root.setAttribute('data-challenge', r.challenge); }
        show(r.message, false);
        if (r.next) setTimeout(function () { location.href = r.next; }, 1500);
      }).catch(function (e) {
        show(e && e.message ? e.message : '인증서를 읽지 못했습니다.', false);
      }).then(function () { busy(false); });
    });
  }

  /* ------------------------------------------------------------ 등록 */
  if (mode === 'register') {
    form.addEventListener('submit', function (ev) {
      ev.preventDefault();
      var pw = form.querySelector('[name="certPassword"]').value;
      var pw2 = form.querySelector('[name="certPassword2"]').value;
      var keep = form.querySelector('[name="keepHere"]');
      var kinds = [/[a-zA-Z]/, /[0-9]/, /[^a-zA-Z0-9]/].filter(function (r) { return r.test(pw); }).length;
      if (pw.length < 10 || kinds < 2) { show('인증서 비밀번호는 10자 이상, 영문·숫자·특수문자 중 두 가지 이상을 섞으세요.', false); return; }
      if (pw !== pw2) { show('인증서 비밀번호 확인이 맞지 않습니다.', false); return; }
      busy(true);
      var pair, serial = hex(crypto.getRandomValues(new Uint8Array(16)));
      var salt = crypto.getRandomValues(new Uint8Array(16)), iv = crypto.getRandomValues(new Uint8Array(12));
      var jwk, sig, file;
      crypto.subtle.generateKey({ name: 'ECDSA', namedCurve: 'P-256' }, true, ['sign', 'verify']).then(function (p) {
        pair = p;
        return crypto.subtle.exportKey('jwk', p.publicKey);
      }).then(function (j) {
        jwk = j;
        return crypto.subtle.sign({ name: 'ECDSA', hash: 'SHA-256' }, pair.privateKey, enc.encode(message('register', serial)));
      }).then(function (s) {
        sig = s;
        return Promise.all([crypto.subtle.exportKey('pkcs8', pair.privateKey), kek(pw, salt, ITER)]);
      }).then(function (r) {
        return crypto.subtle.encrypt({ name: 'AES-GCM', iv: iv }, r[1], r[0]);
      }).then(function (ct) {
        file = JSON.stringify({
          format: 'HJN-CERT', version: 1, loginId: loginId, serial: serial, issuedAt: new Date().toISOString(),
          publicKey: { kty: 'EC', crv: 'P-256', x: jwk.x, y: jwk.y },
          kdf: { name: 'PBKDF2', hash: 'SHA-256', iterations: ITER, salt: b64u(salt) },
          enc: { name: 'AES-GCM', iv: b64u(iv) },
          privateKey: b64u(ct)
        }, null, 1);
        return post(root.getAttribute('data-register'), { serial: serial, x: jwk.x, y: jwk.y, signature: b64u(sig) });
      }).then(function (r) {
        if (!r.ok) {
          if (r.challenge) challenge = r.challenge;
          show(r.message, false);
          if (r.next) setTimeout(function () { location.href = r.next; }, 1500);
          return;
        }
        var a = document.createElement('a');
        a.href = URL.createObjectURL(new Blob([file], { type: 'application/json' }));
        a.download = 'hjn-cert-' + loginId + '.hjncert';
        document.body.appendChild(a);
        a.click();
        setTimeout(function () { URL.revokeObjectURL(a.href); a.remove(); }, 2000);
        if (keep && keep.checked) { try { localStorage.setItem(STORE, file); } catch (e) { /* 저장 못 해도 파일은 있다 */ } }
        else { try { localStorage.removeItem(STORE); } catch (e) { /* 무시 */ } }
        show(r.message + ' 인증서 파일을 내려받았습니다.', true);
        var next = document.getElementById('cert-next');
        next.href = r.next;
        next.hidden = false;
      }).catch(function (e) {
        show('인증서를 만들지 못했습니다: ' + (e && e.message ? e.message : e), false);
      }).then(function () { busy(false); });
    });
  }
})();

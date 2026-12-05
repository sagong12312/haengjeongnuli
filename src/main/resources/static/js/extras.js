// 화면 편의 기능 (없어도 모든 기능은 그대로 됩니다. 저장은 이 브라우저 안에서만)
//  1 표 머리글 눌러 정렬  2 표 바로 찾기  3 표 복사(엑셀에 붙여 넣기)  4 글자 크기  5 맨 위로
//  6 쓰던 글 두고 나가기 경고  7 두 번 눌러 두 번 저장 막기  8 글자 수  9 비밀번호 보기  10 Caps Lock 알림
//  11 날짜 칸 '오늘'  12 최근 본 화면  13 단축키(/ 찾기, g h 홈, ? 도움말)  14 인터넷 끊김 알림  15 번호 복사  16 인쇄 머리말(인쇄한 사람·때)
(function () {
  'use strict';
  var d = document;
  var store = null;
  try { store = window.localStorage; store.getItem('x'); } catch (e) { store = null; }
  function get(k) { try { return store ? store.getItem(k) : null; } catch (e) { return null; } }
  function set(k, v) { try { if (store) store.setItem(k, v); } catch (e) { /* 무시 */ } }
  function el(tag, cls, text) { var e = d.createElement(tag); if (cls) e.className = cls; if (text != null) e.textContent = text; return e; }
  function $$(s, r) { return Array.prototype.slice.call((r || d).querySelectorAll(s)); }
  var main = d.querySelector('main') || d.body;

  /* 1·2·3. 표: 정렬·찾기·복사 (행이 6개 이상인 목록 표) */
  $$('table.list').forEach(function (table) {
    var body = table.tBodies[0];
    var head = table.tHead;
    if (!body || !head || body.rows.length < 2) return;
    var ths = Array.prototype.slice.call(head.rows[0].cells);
    ths.forEach(function (th, idx) {
      if (!th.textContent.trim() || th.querySelector('input,button,a')) return;
      var b = el('button', 'th-sort', th.textContent.trim());
      b.type = 'button';
      b.setAttribute('aria-label', th.textContent.trim() + ' 기준으로 정렬');
      th.textContent = '';
      th.appendChild(b);
      th.setAttribute('aria-sort', 'none');
      b.addEventListener('click', function () {
        var asc = th.getAttribute('aria-sort') !== 'ascending';
        ths.forEach(function (o) { o.setAttribute('aria-sort', 'none'); });
        th.setAttribute('aria-sort', asc ? 'ascending' : 'descending');
        var rows = Array.prototype.slice.call(body.rows);
        rows.sort(function (r1, r2) {
          var a = (r1.cells[idx] ? r1.cells[idx].textContent : '').trim();
          var c = (r2.cells[idx] ? r2.cells[idx].textContent : '').trim();
          var na = parseFloat(a.replace(/[,원%개건]/g, '')), nc = parseFloat(c.replace(/[,원%개건]/g, ''));
          var cmp = !isNaN(na) && !isNaN(nc) && /^-?[\d,.]+/.test(a) && /^-?[\d,.]+/.test(c) ? na - nc : a.localeCompare(c, 'ko');
          return asc ? cmp : -cmp;
        });
        rows.forEach(function (r) { body.appendChild(r); });
      });
    });
    if (body.rows.length < 6) return;
    var bar = el('div', 'table-tools no-print');
    var label = el('label', 'sr-only', '이 표에서 찾기');
    var input = el('input', 'input');
    var id = 'tf' + Math.random().toString(36).slice(2, 8);
    input.id = id; label.setAttribute('for', id);
    input.type = 'search'; input.placeholder = '이 표에서 바로 찾기'; input.maxLength = 50;
    var count = el('span', 'hint');
    var copy = el('button', 'btn btn-plain btn-sm', '표 복사');
    copy.type = 'button';
    copy.title = '엑셀에 붙여 넣을 수 있게 복사합니다';
    bar.appendChild(label); bar.appendChild(input); bar.appendChild(count); bar.appendChild(copy);
    var wrap = table.closest('.table-wrap') || table;
    wrap.parentNode.insertBefore(bar, wrap);
    input.addEventListener('input', function () {
      var w = input.value.trim().toLowerCase();
      var shown = 0;
      Array.prototype.forEach.call(body.rows, function (r) {
        var ok = !w || r.textContent.toLowerCase().indexOf(w) >= 0;
        r.hidden = !ok;
        if (ok) shown++;
      });
      count.textContent = w ? shown + '줄' : '';
    });
    copy.addEventListener('click', function () {
      var lines = [];
      var hdr = ths.map(function (th) { return th.textContent.trim(); });
      lines.push(hdr.join('\t'));
      Array.prototype.forEach.call(body.rows, function (r) {
        if (r.hidden) return;
        lines.push(Array.prototype.map.call(r.cells, function (c) {
          return c.textContent.replace(/\s+/g, ' ').trim();
        }).join('\t'));
      });
      if (navigator.clipboard) {
        navigator.clipboard.writeText(lines.join('\n')).then(function () { copy.textContent = '복사했습니다'; setTimeout(function () { copy.textContent = '표 복사'; }, 1500); });
      }
    });
  });

  /* 4. 글자 크기 (작게·보통·크게) */
  var root = d.documentElement;
  var SIZES = ['sm', 'md', 'lg', 'xl'];
  function applySize(s) { SIZES.forEach(function (x) { root.classList.remove('fs-' + x); }); if (s && s !== 'md') root.classList.add('fs-' + s); }
  applySize(get('hjn-font') || 'md');
  var header = d.querySelector('.site-header .hdr-tools') || d.querySelector('.site-header .inner');
  if (header) {
    var fbox = el('div', 'font-tools no-print');
    var minus = el('button', 'icon-btn', '가−'); minus.type = 'button'; minus.setAttribute('aria-label', '글자 작게');
    var plus = el('button', 'icon-btn', '가+'); plus.type = 'button'; plus.setAttribute('aria-label', '글자 크게');
    fbox.appendChild(minus); fbox.appendChild(plus);
    header.insertBefore(fbox, header.firstChild);
    function step(n) {
      var cur = SIZES.indexOf(get('hjn-font') || 'md');
      var next = SIZES[Math.max(0, Math.min(SIZES.length - 1, cur + n))];
      set('hjn-font', next); applySize(next);
    }
    minus.addEventListener('click', function () { step(-1); });
    plus.addEventListener('click', function () { step(1); });
  }

  /* 5. 맨 위로 */
  var top = el('button', 'to-top no-print', '맨 위로');
  top.type = 'button'; top.hidden = true;
  d.body.appendChild(top);
  var ticking = false;
  window.addEventListener('scroll', function () {
    if (ticking) return; ticking = true;
    window.requestAnimationFrame(function () { top.hidden = window.scrollY < 700; ticking = false; });
  }, { passive: true });
  top.addEventListener('click', function () { window.scrollTo(0, 0); var h = d.querySelector('h1'); if (h) { h.setAttribute('tabindex', '-1'); h.focus({ preventScroll: true }); } });

  /* 6. 쓰던 글 두고 나가기 경고 (글칸이 있는 POST 양식) · 7. 두 번 저장 막기 */
  var dirty = false;
  $$('main form[method=post], main form[method=POST]').forEach(function (f) {
    if (!f.querySelector('textarea, input[type=text], input:not([type])')) return;
    f.addEventListener('input', function () { dirty = true; });
  });
  window.addEventListener('beforeunload', function (e) { if (dirty) { e.preventDefault(); e.returnValue = ''; } });
  d.addEventListener('submit', function (e) {
    var f = e.target;
    dirty = false;
    if (e.defaultPrevented || String(f.method).toLowerCase() !== 'post') return;
    if (f.getAttribute('data-sending')) { e.preventDefault(); return; }
    f.setAttribute('data-sending', '1');
    setTimeout(function () { f.removeAttribute('data-sending'); }, 6000);
  });

  /* 8. 글자 수 (최대 글자가 정해진 큰 글칸) */
  $$('main textarea[maxlength]').forEach(function (t) {
    var max = +t.getAttribute('maxlength');
    if (!max || max < 200) return;
    var c = el('small', 'money-hint');
    t.insertAdjacentElement('afterend', c);
    function upd() { c.textContent = t.value.length.toLocaleString('ko-KR') + ' / ' + max.toLocaleString('ko-KR') + '자'; c.classList.toggle('bad', t.value.length > max * 0.95); }
    t.addEventListener('input', upd); upd();
  });

  /* 9. 비밀번호 보기 · 10. Caps Lock 알림 */
  $$('input[type=password]').forEach(function (p) {
    var box = el('span', 'pw-tools no-print');
    var b = el('button', 'btn btn-plain btn-sm', '보기'); b.type = 'button'; b.setAttribute('aria-pressed', 'false');
    var caps = el('small', 'money-hint bad', 'Caps Lock 이 켜져 있습니다'); caps.hidden = true;
    box.appendChild(b); box.appendChild(caps);
    p.insertAdjacentElement('afterend', box);
    b.addEventListener('click', function () {
      var on = p.type === 'password'; p.type = on ? 'text' : 'password';
      b.textContent = on ? '숨기기' : '보기'; b.setAttribute('aria-pressed', on ? 'true' : 'false');
    });
    p.addEventListener('keyup', function (e) { if (e.getModifierState) caps.hidden = !e.getModifierState('CapsLock'); });
    p.addEventListener('blur', function () { caps.hidden = true; });
  });

  /* 11. 날짜 칸 '오늘' */
  function today() { var t = new Date(); t.setMinutes(t.getMinutes() - t.getTimezoneOffset()); return t.toISOString().slice(0, 10); }
  $$('main form input[type=date]').forEach(function (i) {
    if (i.readOnly || i.disabled) return;
    var b = el('button', 'linkish date-today no-print', '오늘'); b.type = 'button';
    b.setAttribute('aria-label', (i.labels && i.labels[0] ? i.labels[0].textContent.trim() + ' ' : '') + '오늘 날짜 넣기');
    i.insertAdjacentElement('afterend', b);
    b.addEventListener('click', function () { i.value = today(); i.dispatchEvent(new Event('change', { bubbles: true })); });
  });

  /* 12. 최근 본 화면 (이 브라우저에만, 10개) */
  var h1 = d.querySelector('main h1');
  if (h1 && location.pathname !== '/' && !/login|password|reauth|otp/.test(location.pathname)) {
    var list = [];
    try { list = JSON.parse(get('hjn-recent') || '[]'); } catch (e) { list = []; }
    var item = { u: location.pathname + location.search, t: h1.textContent.trim().slice(0, 40) };
    list = [item].concat(list.filter(function (x) { return x.u !== item.u; })).slice(0, 10);
    set('hjn-recent', JSON.stringify(list));
  }
  var recentBox = d.querySelector('[data-recent-pages]');
  if (recentBox) {
    var rl = [];
    try { rl = JSON.parse(get('hjn-recent') || '[]'); } catch (e) { rl = []; }
    rl.forEach(function (x) {
      if (typeof x.u !== 'string' || x.u.charAt(0) !== '/' || x.u.charAt(1) === '/') return;
      var a = el('a', null, x.t); a.href = x.u;
      a.style.cssText = 'text-decoration:none; border:1px solid var(--input); border-radius:999px; padding:8px 14px;';
      recentBox.appendChild(a);
    });
    var sec = recentBox.closest('section');
    if (sec) sec.hidden = rl.length === 0;
  }

  /* 13. 단축키: / 찾기칸, g 다음 h 홈, ? 도움말 */
  var help = el('div', 'kbd-help', '');
  help.hidden = true; help.setAttribute('role', 'dialog'); help.setAttribute('aria-label', '단축키');
  help.innerHTML = '<b>단축키</b><ul><li><kbd>/</kbd> 찾기 칸으로</li><li><kbd>g</kbd> 다음 <kbd>h</kbd> 홈</li><li><kbd>g</kbd> 다음 <kbd>a</kbd> 전자결재</li>'
    + '<li><kbd>g</kbd> 다음 <kbd>r</kbd> 대장</li><li><kbd>?</kbd> 이 안내 열고 닫기</li><li><kbd>Esc</kbd> 닫기</li></ul>';
  d.body.appendChild(help);
  var gWait = false;
  d.addEventListener('keydown', function (e) {
    var a = d.activeElement;
    if (e.ctrlKey || e.metaKey || e.altKey) return;
    if (a && (/INPUT|TEXTAREA|SELECT/.test(a.tagName) || a.isContentEditable)) return;
    if (e.key === 'Escape') { help.hidden = true; return; }
    if (e.key === '?') { help.hidden = !help.hidden; e.preventDefault(); return; }
    if (e.key === '/') {
      var q = d.querySelector('main input[type=search], main input[name=q]');
      if (q) { e.preventDefault(); q.focus(); }
      return;
    }
    if (gWait) {
      gWait = false;
      var to = { h: '/', a: '/approval', r: '/reg' }[e.key];
      if (to) location.href = to;
      return;
    }
    if (e.key === 'g') { gWait = true; setTimeout(function () { gWait = false; }, 1500); }
  });

  /* 14. 인터넷 끊김 알림 */
  var off = el('div', 'offline-bar no-print', '인터넷(내부망) 연결이 끊겼습니다. 다시 연결되면 저장하세요.');
  off.setAttribute('role', 'status'); off.hidden = navigator.onLine !== false;
  d.body.appendChild(off);
  window.addEventListener('offline', function () { off.hidden = false; });
  window.addEventListener('online', function () { off.hidden = true; });

  /* 15. 번호 복사: <code> 로 보여 주는 번호(추적 번호 등)와 굵은 문서·물품 번호 */
  $$('main code').forEach(function (c) {
    if (!navigator.clipboard || c.textContent.trim().length < 3) return;
    var b = el('button', 'linkish copy-btn no-print', '복사'); b.type = 'button';
    b.setAttribute('aria-label', c.textContent.trim() + ' 복사');
    c.insertAdjacentElement('afterend', b);
    b.addEventListener('click', function () { navigator.clipboard.writeText(c.textContent.trim()).then(function () { b.textContent = '복사됨'; }); });
  });

  /* 16. 인쇄 머리말: 인쇄한 때를 위에 남긴다 (워터마크와 함께) */
  window.addEventListener('beforeprint', function () {
    var p = d.getElementById('print-stamp') || el('div', 'print-only');
    p.id = 'print-stamp';
    var now = new Date();
    p.textContent = '출력: ' + now.getFullYear() + '. ' + (now.getMonth() + 1) + '. ' + now.getDate() + '. '
      + String(now.getHours()).padStart(2, '0') + ':' + String(now.getMinutes()).padStart(2, '0') + ' · ' + location.pathname;
    if (!p.parentNode) main.insertBefore(p, main.firstChild);
  });
})();

// 찾은 낱말 강조: data-highlight 가 있는 영역의 [data-hl] 글자에서 찾은 말을 <mark> 로 (글자로만 다룬다)
(function () {
  var box = document.querySelector('[data-highlight]');
  if (!box) return;
  var words = (box.getAttribute('data-highlight') || '').trim().split(/\s+/).filter(function (w) { return w.length > 0; });
  if (!words.length) return;
  var re = new RegExp('(' + words.map(function (w) { return w.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'); }).join('|') + ')', 'gi');
  Array.prototype.forEach.call(box.querySelectorAll('[data-hl]'), function (el) {
    var text = el.textContent;
    var parts = text.split(re);
    if (parts.length < 2) return;
    el.textContent = '';
    parts.forEach(function (part, i) {
      if (i % 2 === 1) { var m = document.createElement('mark'); m.textContent = part; el.appendChild(m); }
      else if (part) el.appendChild(document.createTextNode(part));
    });
  });
})();

// 비밀번호 다시 확인 뒤: 멈췄던 관리 작업을 바로 이어서 보낸다
(function () {
  var f = document.querySelector('form[data-auto-post]');
  if (f) setTimeout(function () { f.submit(); }, 300);
})();

// 우편·택배 발송: 주소록에서 골라 채우기, 종류·통수로 예상 요금 보여 주기
(function () {
  var form = document.querySelector('form[data-send-form]');
  if (!form) return;
  var book = form.querySelector('[data-address-book]');
  if (book) {
    book.addEventListener('change', function () {
      var o = book.options[book.selectedIndex];
      if (!o || !o.value && !o.getAttribute('data-name')) return;
      [['toName', 'data-name'], ['toZip', 'data-zip'], ['toAddr', 'data-addr'], ['toAddr2', 'data-addr2'], ['toTel', 'data-tel']].forEach(function (p) {
        var el = form.querySelector('[name=' + p[0] + ']');
        if (el) el.value = o.getAttribute(p[1]) || '';
      });
    });
  }
  var rates = {};
  (form.getAttribute('data-rates') || '').split('|').forEach(function (kv) {
    var i = kv.lastIndexOf('=');
    if (i > 0) rates[kv.substring(0, i)] = parseInt(kv.substring(i + 1), 10) || 0;
  });
  var kind = form.querySelector('[name=kind]');
  var qty = form.querySelector('[name=qty]');
  var out = form.querySelector('[data-fee-estimate]');
  var zip = form.querySelector('[name=toZip]');
  function show() {
    if (!out || !kind) return;
    var n = parseInt((qty && qty.value || '1').replace(/[^0-9]/g, ''), 10) || 1;
    var r = rates[kind.value] || 0;
    out.textContent = r > 0 ? '예상 요금: ' + (r * n).toLocaleString('ko-KR') + '원 (' + r.toLocaleString('ko-KR') + '원 × ' + n + '통, 규격 25g 기준 · 부서 부과)'
      : '이 종류는 요금을 발송할 때 우편 담당이 적습니다.';
  }
  var weight = form.querySelector('[name=weight]');
  var LIMIT = { '준등기': 200 };
  function checkWeight() {
    if (!weight || !kind) return;
    var g = parseInt((weight.value || '').replace(/[^0-9]/g, ''), 10);
    var max = LIMIT[kind.value];
    weight.setCustomValidity(max && g > max ? kind.value + '은(는) ' + max + 'g까지만 접수됩니다. 등기우편이나 택배로 바꿔 주세요.' : '');
  }
  if (weight) weight.addEventListener('input', checkWeight);
  if (kind) kind.addEventListener('change', checkWeight);
  if (kind) kind.addEventListener('change', show);
  if (qty) qty.addEventListener('input', show);
  if (zip) zip.addEventListener('blur', function () {
    var d = zip.value.replace(/[^0-9]/g, '');
    zip.setCustomValidity(d === '' || d.length === 5 ? '' : '우편번호는 숫자 5자리입니다.');
    if (d.length === 5) zip.value = d;
  });
  show();
})();

// 동의 '모두' 체크 (각 항목은 따로 남는다)
(function () {
  Array.prototype.forEach.call(document.querySelectorAll('[data-check-all]'), function (all) {
    var group = all.getAttribute('data-check-all');
    var items = document.querySelectorAll('[data-consent="' + group + '"]');
    all.addEventListener('change', function () {
      Array.prototype.forEach.call(items, function (i) { i.checked = all.checked; });
    });
    Array.prototype.forEach.call(items, function (i) {
      i.addEventListener('change', function () {
        all.checked = Array.prototype.every.call(items, function (x) { return x.checked; });
      });
    });
  });
})();
